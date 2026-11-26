package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.painel.EsperaDoLockDeTeste;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.Propaga;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAV.8 (garantias 6 e 8): a reserva única em {@code retomada_envio} e o envio sob o lock da conversa. Duas voltas do laço (duas threads) sobre a mesma
 * conversa enviam uma vez só; a reserva {@code enviando} que a queda deixou vira {@code incerta} na subida e nunca é reenviada; a {@code mensagem_enviada}
 * existe antes de o lock ser solto; a resposta do contato que chega enquanto o laço espera o lock cancela a tentativa.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(600)
class ReservaDaRetomadaTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);

	@Autowired
	LocksDeConversa locks;
	@Autowired
	EsperaDoLockDeTeste esperaDoLock;
	@Autowired
	RepositorioDaRetomada repositorio;

	private int somar(List<Callable<Integer>> tarefas) {
		return emParalelo(tarefas).stream().mapToInt(Integer::intValue).sum();
	}

	// ---------------- duas threads, uma vez só ----------------

	@Test
	void cav8_1_varias_voltas_simultaneas_sobre_a_mesma_conversa_enviam_uma_vez_so() {
		evo.antesDeResponderSendText((pedido, id) -> Thread.sleep(150));
		for (int rodada = 1; rodada <= 6; rodada++) {
			retomavel(numA, jidN(20 + rodada), SEGUNDA_1830);
			relogio.definir(QUARTA_12H.plusMinutes(rodada * 5L));
			// um número, uma conversa vencida na rodada: as outras já têm a sua reserva (e o espaçamento de 45 s pesa só a quem chega depois)
			jdbc.sql("UPDATE retomada_config SET proximo_envio_em = NULL").update();
			var tarefas = new ArrayList<Callable<Integer>>();
			for (int t = 0; t < 4; t++) {
				tarefas.add(() -> laco.voltar());
			}
			assertThat(somar(tarefas)).as("rodada " + rodada).isEqualTo(1);
			assertThat(envios()).as("rodada " + rodada).hasSize(rodada);
			assertThat(reservas()).isEqualTo(rodada);
			assertThat(contar("mensagem", "papel = 'atendente'")).isEqualTo(rodada);
			assertThat(contar("atendimento_evento", "tipo = 'retomada_enviada'")).isEqualTo(rodada);
			assertThat(contar("mensagem_enviada", "")).isEqualTo(rodada);
		}
	}

	@Test
	void cav8_2_o_laco_pelo_percurso_dos_clientes_e_a_volta_direta_juntos_tambem_enviam_uma_vez() {
		evo.antesDeResponderSendText((pedido, id) -> Thread.sleep(200));
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		int enviadas = somar(List.of(() -> laco.voltar(), () -> ForaDoContexto.chamar(laco::voltarEmCadaCliente), () -> laco.voltar()));
		assertThat(enviadas).isEqualTo(1);
		assertThat(envios()).hasSize(1);
		assertThat(reservas()).isEqualTo(1);
	}

	@Test
	void cav8_3_a_reserva_e_unica_por_conversa_sequencia_e_tentativa_ate_na_corrida_do_banco() {
		long c = retomavel(CLI);
		String inicio = F.format(SEGUNDA_1830);
		AtomicInteger vencedores = new AtomicInteger();
		var tarefas = new ArrayList<Callable<Integer>>();
		for (int i = 0; i < 16; i++) {
			tarefas.add(() -> {
				long id = repositorio.reservar(c, inicio, 1, F.format(relogio()));
				if (id > 0) {
					vencedores.incrementAndGet();
				}
				return id > 0 ? 1 : 0;
			});
		}
		assertThat(somar(tarefas)).isEqualTo(1);
		assertThat(vencedores.get()).isEqualTo(1);
		assertThat(reservas()).isEqualTo(1);
		assertThat(repositorio.reservar(c, inicio, 1, F.format(relogio()))).as("a mesma chave de novo").isZero();
		assertThat(repositorio.reservar(c, inicio, 2, F.format(relogio()))).as("outra tentativa é outra chave").isPositive();
	}

	// ---------------- queda entre o envio e a marca ----------------

	@Test
	void cav8_4_enviando_na_subida_vira_incerta_e_a_tentativa_nunca_e_reenviada() {
		long c = retomavel(CLI);
		jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (?, ?, 1, 'enviando', ?)")
				.params(c, F.format(SEGUNDA_1830), F.format(QUARTA_12H.minusMinutes(1))).update();
		assertThat(laco.recuperarNaSubida()).isEqualTo(1);
		assertThat(reservas("incerta")).isEqualTo(1);
		assertThat(reservas("enviando")).isZero();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("a tentativa 1 está resolvida como incerta: nada é reenviado").isZero();
		assertThat(envios()).isEmpty();
		// a 2ª tentativa (3 dias) segue o curso e é a próxima: nunca a 1ª de novo
		var saidas = andarPor(grade(QUARTA_12H, QUARTA_12H.plusDays(4), Duration.ofHours(1)));
		assertThat(saidas).hasSize(1);
		assertThat(textosEnviados()).containsExactly("Passando para saber se ficou alguma dúvida 🙂");
		assertThat(contar("retomada_envio", "tentativa = 1")).isEqualTo(1);
	}

	@Test
	void cav8_5_a_subida_nao_toca_nas_enviadas_nem_nas_falhadas_so_nas_enviando() {
		long c = retomavel(CLI);
		for (String estado : List.of("enviada", "falhou", "incerta", "enviando")) {
			int tentativa = List.of("enviada", "falhou", "incerta", "enviando").indexOf(estado) + 1;
			if (tentativa > 3) {
				// a CHECK só deixa tentativas de 1 a 3: a 4ª reserva vai em outra sequência
				jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (?, ?, 1, ?, ?)")
						.params(c, F.format(SEGUNDA_1830.minusDays(5)), estado, F.format(QUARTA_12H)).update();
				continue;
			}
			jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (?, ?, ?, ?, ?)")
					.params(c, F.format(SEGUNDA_1830), tentativa, estado, F.format(QUARTA_12H)).update();
		}
		assertThat(laco.recuperarNaSubida()).isEqualTo(1);
		assertThat(reservas("enviada")).isEqualTo(1);
		assertThat(reservas("falhou")).isEqualTo(1);
		assertThat(reservas("incerta")).isEqualTo(2);
		assertThat(reservas("enviando")).isZero();
	}

	@Test
	void cav8_6_enviando_com_mais_de_5_minutos_na_volta_normal_vira_incerta_e_com_menos_continua_e_segura() {
		long c = retomavel(CLI);
		relogio.definir(QUARTA_12H);
		jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (?, ?, 1, 'enviando', ?)")
				.params(c, F.format(SEGUNDA_1830), F.format(QUARTA_12H.minusMinutes(2))).update();
		assertThat(laco.voltar()).isZero();
		assertThat(reservas("enviando")).as("2 min: pode ainda estar enviando").isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(4));
		assertThat(laco.voltar()).isZero();
		assertThat(reservas("incerta")).as("mais de 5 min: a queda a deixou").isEqualTo(1);
		assertThat(envios()).isEmpty();
	}

	@Test
	void cav8_7_queda_depois_do_envio_e_antes_da_marca_a_mensagem_saiu_uma_vez_e_nunca_sai_de_novo() {
		long c = retomavel(CLI);
		relogio.definir(QUARTA_12H);
		// o processo "cai" ao marcar: o UPDATE que fecha a reserva é abortado (a mensagem já saiu e já está gravada)
		PostgresDeTeste.gatilho("vr_falha_na_marca", "BEFORE UPDATE", "retomada_envio", "NEW.estado = 'enviada'", "queda simulada");
		laco.voltar();
		assertThat(envios()).as("a mensagem saiu").hasSize(1);
		assertThat(reservas("enviando")).as("e a reserva ficou 'enviando'").isEqualTo(1);
		PostgresDeTeste.removerGatilho("vr_falha_na_marca");
		// a volta seguinte (e a subida) nunca a reenviam
		assertThat(laco.voltar()).isZero();
		assertThat(laco.recuperarNaSubida()).isEqualTo(1);
		assertThat(reservas("incerta")).isEqualTo(1);
		assertThat(andarPor(grade(QUARTA_12H.plusMinutes(1), QUARTA_12H.plusHours(20), Duration.ofHours(1)))).as("a 2ª tentativa só vence na quinta 18:30")
				.isEmpty();
		assertThat(envios()).hasSize(1);
		assertThat(contar("mensagem", "conversa_id = ? AND papel = 'atendente'", c)).isEqualTo(1);
	}

	// ---------------- o lock da conversa ----------------

	@Test
	void cav8_8_a_mensagem_enviada_e_a_mensagem_da_retomada_existem_antes_de_o_lock_da_conversa_ser_solto() throws Exception {
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		var dentro = new CountDownLatch(1);
		evo.antesDeResponderSendText((pedido, id) -> dentro.countDown());
		var pool = Executors.newSingleThreadExecutor();
		try {
			var voltaDoLaco = pool.submit(Propaga.call(() -> laco.voltar()));
			assertThat(dentro.await(20, TimeUnit.SECONDS)).as("o envio chegou à Evolution falsa").isTrue();
			// quem consegue o lock da conversa só o consegue depois de o laço soltá-lo: o que ele vê é o estado "ao soltar"
			var visto = locks.comLock(numA, CLI, Duration.ofSeconds(20), () -> new long[]{contar("mensagem_enviada", ""),
					contar("mensagem", "papel = 'atendente'"), contar("retomada_envio", "wa_msg_id IS NOT NULL"),
					contar("atendimento_evento", "tipo = 'retomada_enviada'")});
			assertThat(visto).as("mensagem_enviada, mensagem, wa_msg_id da reserva e evento, todos gravados antes de soltar").containsExactly(1, 1, 1, 1);
			assertThat(voltaDoLaco.get(20, TimeUnit.SECONDS)).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(envios()).hasSize(1);
	}

	@Test
	void cav8_9_o_contato_que_responde_enquanto_o_laco_espera_o_lock_cancela_a_tentativa() throws Exception {
		long c = retomavel(CLI);
		relogio.definir(QUARTA_12H);
		var travado = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			var segurando = pool.submit(Propaga.call(() -> locks.comLock(numA, CLI, () -> {
				travado.countDown();
				try {
					soltar.await(30, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
				return null;
			})));
			assertThat(travado.await(10, TimeUnit.SECONDS)).isTrue();
			var volta = pool.submit(Propaga.call(() -> laco.voltar()));
			Thread.sleep(600); // o laço já escolheu a conversa e espera o lock
			// o contato responde nesse intervalo (a mensagem entra pelo banco, como o webhook a gravaria)
			semearMensagem(c, "user", "oi! pode sim", F.format(QUARTA_12H.plusSeconds(1)));
			soltar.countDown();
			assertThat(volta.get(30, TimeUnit.SECONDS)).as("reconferida sob o lock: o contato respondeu, nada é reservado nem enviado").isZero();
			segurando.get(10, TimeUnit.SECONDS);
		}
		finally {
			soltar.countDown();
			pool.shutdownNow();
		}
		assertThat(envios()).isEmpty();
		assertThat(reservas()).isZero();
	}

	@Test
	void cav8_10_conversa_ocupada_pelo_atendimento_nao_envia_e_a_volta_tenta_a_proxima_conversa() throws Exception {
		retomavel(numA, jidN(10), SEGUNDA_1830);
		retomavel(numA, jidN(11), SEGUNDA_1830);
		relogio.definir(QUARTA_12H);
		esperaDoLock.espera = Duration.ofMillis(300);
		var travado = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var pool = Executors.newSingleThreadExecutor();
		try {
			pool.submit(Propaga.call(() -> locks.comLock(numA, jidN(10), () -> {
				travado.countDown();
				try {
					soltar.await(30, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
				return null;
			})));
			assertThat(travado.await(10, TimeUnit.SECONDS)).isTrue();
			assertThat(laco.voltar()).as("a 10 está ocupada: sai a 11").isEqualTo(1);
			assertThat(envios()).extracting(Enviado::number).containsExactly(jidN(11));
			assertThat(reservas()).isEqualTo(1);
		}
		finally {
			soltar.countDown();
			pool.shutdownNow();
			esperaDoLock.espera = Duration.ofSeconds(20);
		}
		relogio.definir(QUARTA_12H.plusSeconds(60));
		assertThat(laco.voltar()).as("liberado o lock, a 10 não foi esquecida").isEqualTo(1);
		assertThat(envios()).extracting(Enviado::number).containsExactly(jidN(11), jidN(10));
	}
}
