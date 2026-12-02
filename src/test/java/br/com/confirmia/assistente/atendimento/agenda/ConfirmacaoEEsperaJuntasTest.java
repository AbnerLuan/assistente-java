package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/**
 * Integração AG5 + AG6 (DG5.1, DG5.3, DG6.4): o laço da confirmação e o laço da lista de espera, juntos no mesmo número, dividem a mesma vez (o espaçamento de 45 a 180 s) e o mesmo teto de 40
 * mensagens por dia. A Evolution é a falsa do loopback.
 */
class ConfirmacaoEEsperaJuntasTest extends BaseDaEspera {

	/** Roda os dois laços na mesma largada; devolve quanto cada um enviou somado. */
	private int osDoisJuntos() throws Exception {
		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			Callable<Integer> confirmacao = () -> {
				largada.await();
				return laco.voltarEmCadaCliente();
			};
			Callable<Integer> espera = () -> {
				largada.await();
				return lacoDaEspera.voltarEmCadaCliente();
			};
			var futuros = new ArrayList<java.util.concurrent.Future<Integer>>();
			futuros.add(pool.submit(confirmacao));
			futuros.add(pool.submit(espera));
			largada.countDown();
			int total = 0;
			for (var f : futuros) {
				total += f.get(90, TimeUnit.SECONDS);
			}
			return total;
		}
		finally {
			pool.shutdownNow();
		}
	}

	private static String ts(Instant i) {
		return i.toString();
	}

	private void semearEnviadas(long numeroId, int n) {
		Instant hoje = emSp(15, 9, 0);
		for (int i = 0; i < n; i++) {
			long dummy = compromisso("Antigo " + i, null, null, emSp(1, 8, 0).plus(Duration.ofMinutes(i)), "atendido");
			semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numeroId + ", " + dummy
					+ ", 'confirmacao', '" + ts(emSp(1, 8, 0).plus(Duration.ofMinutes(i))) + "', '" + ts(hoje) + "', 'enviada')");
		}
	}

	private String linhasDeEnvio() {
		return jdbc.sql("SELECT string_agg(tipo || '/' || estado || '/' || coalesce(compromisso_id::text, 'e' || espera_id), ', ') FROM agenda_envio")
				.query(String.class).single();
	}

	/** As mensagens ao contato que contam no teto do número (os mesmos tipos do teto); {@code efeitos_aplicados}, por exemplo, é só a marca de que os efeitos da IA foram entregues, não uma mensagem. */
	private long mensagensDeHoje(long numeroId) {
		return jdbc.sql("SELECT count(*) FROM agenda_envio WHERE numero_id = ? AND estado IN ('reservada', 'enviada', 'incerta') "
				+ "AND tipo IN ('confirmacao', 'lembrete', 'oferta_da_espera', 'aprovado', 'expirado') AND reservada_em >= ?")
				.params(numeroId, java.time.OffsetDateTime.ofInstant(emSp(15, 0, 0), java.time.ZoneOffset.UTC)).query(Long.class).single();
	}

	private void prepararConfirmacoesEVagas() {
		for (int i = 0; i < 3; i++) {
			compromisso("Pessoa " + i, null, conversaDe("554299999" + String.format("%04d", 100 + i) + "@s.whatsapp.net", "P" + i), sexta(9 + i, 0), "marcado");
		}
		entrar(conversaDe(CLI, "Ana"), dias(), periodos());
		entrar(conversaDe(CLI2, "Bia"), dias(), periodos());
		liberar(ocupar(quintaProxima(14, 0)));
		liberar(ocupar(quintaProxima(16, 0)));
	}

	@Test
	void os_dois_lacos_juntos_no_mesmo_numero_mandam_uma_mensagem_so_por_espacamento() throws Exception {
		prepararConfirmacoesEVagas();
		osDoisJuntos();
		assertThat(mensagensDeHoje(numA)).as("a vez do número é uma só: confirmação ou oferta, nunca as duas juntas; linhas: " + linhasDeEnvio()).isEqualTo(1);
		assertThat(envios()).hasSize(1);
	}

	@Test
	void os_dois_lacos_juntos_nao_passam_do_teto_de_40_do_numero() throws Exception {
		semearEnviadas(numA, 39);
		prepararConfirmacoesEVagas();
		osDoisJuntos();
		assertThat(mensagensDeHoje(numA)).as("39 já enviadas: só cabe mais uma, de qualquer dos laços").isLessThanOrEqualTo(40);
		assertThat(envios()).hasSize(1);
		// o espaçamento passa e o teto segura os dois laços
		relogio.avancar(Duration.ofSeconds(300));
		assertThat(laco.voltarEmCadaCliente() + lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(mensagensDeHoje(numA)).isEqualTo(40);
	}

	@Test
	void sem_envio_a_vez_volta_e_o_outro_laco_manda_na_mesma_volta_seguinte() {
		// só a lista de espera tem o que enviar: a vez que a confirmação reivindicou e devolveu não segura a oferta
		entrar(conversaDe(CLI, "Ana"), dias(), periodos());
		liberar(ocupar(quintaProxima(14, 0)));
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).hasSize(1);
	}
}
