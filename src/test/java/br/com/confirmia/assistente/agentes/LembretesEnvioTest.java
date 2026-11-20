package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11b.7 a CA11b.10: a rotina dos lembretes das pendencias (D4 a D8, central.py:1081-1327), uma volta por chamada de
 * {@code LembretesDaCentral#verificarUmaVez}. O envio e SEMPRE para a Evolution falsa (loopback) e a Central e a falsa do loopback.
 * Tempo pelo RelogioDeTeste (calendario e monotonico).
 *
 * <p>
 * Textos de log esperados (iguais ao Python): {@code Lembrete da pendência <id> enviado, mas não marcado na Central: <msg>},
 * {@code ... (HTTP <n>): <texto>}, {@code Lembrete da pendência <id>: a Central não acha mais a pendência},
 * {@code Lembrete da pendência <id> reservado sem desfecho: marco na Central sem reenviar},
 * {@code Lembrete da pendência <id> não foi enviado; tento de novo na próxima volta},
 * {@code Lembrete da pendência <id> sem desfecho no envio (pode ter saído): não reenvio, só marco na Central},
 * {@code Lembrete da pendência <id>: falha (<NomeDaExcecao>): <msg sem token>}, {@code Lembretes da Central: <msg>},
 * {@code Lembretes da Central: HTTP <n> (<texto>)}, {@code Lembretes da Central: item sem id ou sem lembrarEm ignorado},
 * {@code Lembretes da Central: <n> adiado(s) para a próxima hora, limite de 10 por hora}.
 */
@Timeout(600)
class LembretesEnvioTest extends BaseDaRotina {

	static final String ITEM_IGNORADO = "Lembretes da Central: item sem id ou sem lembrarEm ignorado";

	// ------------------------------------------------------------------------------------------------ CA11b.7

	// port: test_rotina_envia_marca_e_grava_tudo, test_ca19_6_mensagem_enviada_gravada_pelo_canal_falso_do_conftest
	@Test
	void ca11b_7_reserva_envia_ao_dono_grava_mensagem_enviada_marca_sem_corpo_e_devolve_1() {
		falsa.lembretes.add(Map.of("id", 7, "texto", "Pagar IPVA", "observacao", "cota única", "lembrarEm", "2026-10-22T11:00:00Z"));
		assertThat(volta()).isEqualTo(1);
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA\ncota única");
		assertThat(todosOsEnvios()).hasSize(1);
		assertThat(todosOsEnvios().getFirst().number()).isEqualTo(DONO);
		// mensagem_enviada gravada pelo canal, na conversa do dono
		var linhas = jdbc.sql("SELECT wa_msg_id, conversa_id, numero_id FROM mensagem_enviada").query().listOfRows();
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst().get("wa_msg_id")).isEqualTo("BOT1");
		assertThat(num(linhas.getFirst().get("conversa_id"))).isEqualTo(dono.id());
		assertThat(num(linhas.getFirst().get("numero_id"))).isEqualTo(idPrincipal);
		// a marcacao: POST sem corpo e sem Idempotency-Key
		var marcacoes = central.pedidos("POST", "/lembrete-enviado");
		assertThat(marcacoes).hasSize(1);
		var m = marcacoes.getFirst();
		assertThat(m.caminho()).isEqualTo(PREFIXO + "/pendencias/7/lembrete-enviado");
		assertThat(m.corpo()).isEmpty();
		assertThat(m.temHeader("idempotency-key")).isFalse();
		assertThat(m.temHeader("content-type")).isFalse();
		var r = reserva(7, "2026-10-22T11:00:00+00:00");
		assertThat(r).isNotNull();
		assertThat(num(r.get("conversa_id"))).isEqualTo(dono.id());
		assertThat(r.get("reservado_em")).isEqualTo(em(0));
		assertThat(r.get("enviado_em")).isEqualTo(em(0));
		assertThat(r.get("marcado_em")).isEqualTo(em(0));
		// a ordem: lista, (envio), marca
		assertThat(falsa.ordem).containsExactly("listar_lembretes", "envio:ok", "marcar:7");
		// proxima volta: a Central nao lista mais, nada sai
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}

	// D5: ordem fixa. Dentro do envio (pelo gancho da Evolution falsa): lock da conversa seguro, trava de envio do texto no jid,
	// reserva ja gravada (sem enviado_em) e nenhuma mensagem_enviada ainda.
	// port: test_ca19_6_envio_sob_os_locks_e_reserva_antes
	@Test
	void ca11b_7_dentro_do_envio_o_lock_e_a_trava_estao_seguros_e_a_reserva_ja_existe() {
		var vistos = new CopyOnWriteArrayList<String>();
		evo.antesDeResponderSendText((pedido, id) -> {
			vistos.add("lock=" + locks.ocupado(idPrincipal, DONO));
			vistos.add("trava=" + travas.emCurso().stream()
				.anyMatch(e -> e.jid().equals(DONO) && e.numeroId() == idPrincipal && e.texto().equals("Lembrete: Pagar IPVA (vence hoje, alta)")));
			var reservado = jdbc.sql("SELECT enviado_em FROM central_lembrete WHERE pendencia_id = 7").query().listOfRows();
			vistos.add("reservado=" + reservado.size() + "/" + (reservado.isEmpty() ? "-" : reservado.getFirst().get("enviado_em")));
		});
		falsa.lembretes.add(item());
		assertThat(volta()).isEqualTo(1);
		assertThat(vistos).containsExactly("lock=true", "trava=true", "reservado=1/null");
	}

	// "grava mensagem_enviada antes de soltar o lock" (garantia 9): quem pega o lock da conversa depois do envio ja a ve
	// port: test_ca19_6_canal_real_grava_mensagem_enviada_sob_o_lock
	@Test
	void ca11b_7_a_mensagem_enviada_ja_esta_gravada_quando_o_lock_da_conversa_e_solto() throws Exception {
		var noEnvio = new java.util.concurrent.CountDownLatch(1);
		evo.antesDeResponderSendText((p, id) -> {
			noEnvio.countDown();
			dormir(300);
		});
		falsa.lembretes.add(item());
		var rotina = Thread.ofVirtual().start(() -> volta());
		assertThat(noEnvio.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
		// outro envio/resposta da mesma conversa espera o lembrete acabar e ja ve a mensagem_enviada
		int vistas = locks.comLock(idPrincipal, DONO, () -> contar("mensagem_enviada", "conversa_id = ?", dono.id()));
		rotina.join(20_000);
		assertThat(vistas).isEqualTo(1);
	}

	// port: test_ca19_6_espera_o_lock_da_conversa
	@Test
	void ca11b_7_uma_resposta_longa_segurando_o_lock_da_conversa_atrasa_o_lembrete() throws Exception {
		falsa.lembretes.add(item());
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var soltar = new java.util.concurrent.CountDownLatch(1);
		var dono_ = Thread.ofVirtual().start(() -> locks.comLock(idPrincipal, DONO, () -> {
			segurando.countDown();
			await(soltar);
			return null;
		}));
		assertThat(segurando.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
		var resultado = new java.util.concurrent.atomic.AtomicInteger(-1);
		var volta = Thread.ofVirtual().start(() -> resultado.set(volta()));
		dormir(400);
		// nada reservado nem enviado enquanto a conversa esta ocupada
		assertThat(tentativas()).isZero();
		assertThat(reservas()).isZero();
		assertThat(resultado.get()).isEqualTo(-1);
		soltar.countDown();
		volta.join(20_000);
		dono_.join(5_000);
		assertThat(resultado.get()).isEqualTo(1);
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA (vence hoje, alta)");
	}

	// o contrario: o lock de OUTRA conversa nao espera
	@Test
	void ca11b_7_o_lock_de_outra_conversa_nao_atrasa_o_lembrete() throws Exception {
		falsa.lembretes.add(item());
		conv(OUTRO);
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var soltar = new java.util.concurrent.CountDownLatch(1);
		var outro = Thread.ofVirtual().start(() -> locks.comLock(idPrincipal, OUTRO, () -> {
			segurando.countDown();
			await(soltar);
			return null;
		}));
		assertThat(segurando.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
		long inicio = System.nanoTime();
		assertThat(volta()).isEqualTo(1);
		assertThat((System.nanoTime() - inicio) / 1e9).as("nao espera o lock de outra conversa").isLessThan(8.0);
		soltar.countDown();
		outro.join(5_000);
	}

	// port: test_ca19_6_espera_a_trava_de_envio_do_jid
	@Test
	void ca11b_7_a_trava_de_envio_do_jid_segurada_por_outro_numero_atrasa_o_lembrete() throws Exception {
		falsa.lembretes.add(item());
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var soltar = new java.util.concurrent.CountDownLatch(1);
		var outro = Thread.ofVirtual().start(() -> travas.comTrava(DONO, idPrincipal + 999, "resposta de outro numero", () -> {
			segurando.countDown();
			await(soltar);
			return null;
		}));
		assertThat(segurando.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
		var resultado = new java.util.concurrent.atomic.AtomicInteger(-1);
		var volta = Thread.ofVirtual().start(() -> resultado.set(volta()));
		dormir(400);
		assertThat(tentativas()).isZero();
		soltar.countDown();
		volta.join(20_000);
		outro.join(5_000);
		assertThat(resultado.get()).isEqualTo(1);
	}

	// port: test_cancelado_na_espera_do_lock_nada_fica_reservado
	@Test
	void ca11b_7_interrompido_na_espera_do_lock_nada_fica_reservado_e_a_proxima_volta_envia() throws Exception {
		falsa.lembretes.add(item());
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var soltar = new java.util.concurrent.CountDownLatch(1);
		var dono_ = Thread.ofVirtual().start(() -> locks.comLock(idPrincipal, DONO, () -> {
			segurando.countDown();
			await(soltar);
			return null;
		}));
		assertThat(segurando.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
		var volta = Thread.ofVirtual().start(() -> {
			try {
				volta();
			}
			catch (RuntimeException esperado) {
				// a interrupcao pode subir como excecao: D5, nao e tratada como FALHOU
			}
		});
		dormir(300);
		volta.interrupt();
		volta.join(10_000);
		soltar.countDown();
		dono_.join(5_000);
		assertThat(reservas()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(volta()).isEqualTo(1);
	}

	// ---------------------------------------------------------------------------------------------- texto do lembrete

	static Stream<Arguments> observacoesVazias() {
		return Stream.of(Arguments.of((Object) null), Arguments.of(""), Arguments.of("   "), Arguments.of(5), Arguments.of(List.of("x")),
				Arguments.of(true));
	}

	// port: test_rotina_texto_sem_observacao_uma_linha
	@ParameterizedTest
	@MethodSource("observacoesVazias")
	void ca11b_7_sem_observacao_valida_o_texto_e_uma_linha(Object obs) {
		var i = item();
		i.put("observacao", obs);
		falsa.lembretes.add(i);
		assertThat(volta()).isEqualTo(1);
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA (vence hoje, alta)");
	}

	// port: test_rotina_texto_cai_para_o_titulo_e_unicode
	@Test
	void ca11b_7_o_texto_cai_para_o_titulo_e_preserva_unicode() {
		var i = item();
		i.put("texto", null);
		i.put("titulo", "Ligar 😀 ‮dentista");
		i.put("observacao", "ação\nlinha 2");
		falsa.lembretes.add(i);
		volta();
		assertThat(textos()).containsExactly("Lembrete: Ligar 😀 ‮dentista\nação\nlinha 2");
	}

	@Test
	void ca11b_7_sem_texto_nem_titulo_vale_pendencia_da_central_e_o_texto_e_aparado() {
		falsa.lembretes.add(Map.of("id", 7, "lembrarEm", LEMB));
		falsa.lembretes.add(Map.of("id", 8, "texto", "  A  ", "observacao", "  B  ", "lembrarEm", LEMB));
		assertThat(volta()).isEqualTo(2);
		assertThat(textos()).containsExactly("Lembrete: pendência da Central", "Lembrete: A\nB");
	}

	// o texto vem da Central e nao passa pelo SemToken (D11): vai ao dono como veio; a Central nao manda o token no item
	@Test
	void ca11b_7_o_texto_gigante_vai_inteiro() {
		String enorme = "x".repeat(5000) + "😀";
		falsa.lembretes.add(item(7, enorme, LEMB));
		assertThat(volta()).isEqualTo(1);
		assertThat(textos()).containsExactly("Lembrete: " + enorme);
	}

	// --------------------------------------------------------------------------------------- itens, chave e ignorados

	static Stream<Arguments> itensEstranhos() {
		var lixo = new ArrayList<Object>();
		lixo.add(null);
		lixo.add(1);
		lixo.add("x");
		lixo.add(List.of());
		lixo.add(Map.of("id", true, "lembrarEm", "x"));
		lixo.add(Map.of("id", 0, "lembrarEm", "x"));
		lixo.add(Map.of("id", -3, "lembrarEm", "x"));
		lixo.add(Map.of("id", 4));
		lixo.add(Map.of("id", 4, "lembrarEm", ""));
		lixo.add(Map.of("id", 4, "lembrarEm", "   "));
		lixo.add(Map.of("id", "4", "lembrarEm", "x"));
		lixo.add(Map.of("id", 7.0, "lembrarEm", "x"));
		lixo.add(Map.of("id", 4, "lembrarEm", 5));
		lixo.add(Map.of("id", 4, "lembrarEm", List.of("x")));
		lixo.add(new LinkedHashMap<>(java.util.Collections.singletonMap("id", null)));
		return Stream.of(Arguments.of(Map.of("itens", lixo)));
	}

	// port: test_rotina_itens_estranhos_sao_ignorados
	@ParameterizedTest
	@MethodSource("itensEstranhos")
	void ca11b_10_itens_sem_chave_sao_ignorados_com_o_aviso_uma_vez_por_hora(Map<String, Object> corpo) {
		falsa.corpoLembretes = corpo;
		assertThat(volta()).isZero();
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(reservas()).isZero();
		assertThat(marcacoesDeLembrete()).isZero();
		assertThat(avisos(ITEM_IGNORADO)).as("uma vez por hora, mesmo com varios itens e voltas").isEqualTo(1);
		// uma hora depois: avisa de novo
		relogio.avancar(Duration.ofSeconds(3601));
		volta();
		assertThat(avisos(ITEM_IGNORADO)).isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"itens\":null}", "{\"itens\":{\"id\":1}}", "{\"itens\":\"x\"}", "{\"itens\":[]}", "[]", "{\"texto\":5}",
			"{\"itens\":5}" })
	void ca11b_10_itens_que_nao_e_lista_ou_vazia_nao_envia_nem_avisa_de_item(String corpo) {
		falsa.falhasGetLembretes.add(Resp.jsonCru(200, corpo.getBytes()));
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(reservas()).isZero();
		assertThat(avisos(ITEM_IGNORADO)).isZero();
	}

	// port: test_rotina_lista_vazia
	@Test
	void ca11b_10_lista_vazia_nao_envia_nada() {
		falsa.corpoLembretes = Map.of("itens", List.of(), "texto", "Nenhuma pendência.");
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(marcacoesDeLembrete()).isZero();
		assertThat(consultasDeLembrete()).isEqualTo(1);
		var p = central.pedidos().getFirst();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo(PREFIXO + "/pendencias/lembretes");
		assertThat(p.temHeader("idempotency-key")).isFalse();
	}

	// D8: o lembrarEm ilegivel fica cru; o legivel e normalizado para UTC; sem fuso vale Sao Paulo; aparado
	@Test
	void ca11b_8_a_chave_do_lembrete_normaliza_para_utc_e_o_ilegivel_fica_cru() {
		falsa.lembretes.add(item(1, "A", "2026-10-18T08:00:00-03:00"));
		falsa.lembretes.add(item(2, "B", "  2026-10-18T11:00:00.000Z  "));
		falsa.lembretes.add(item(3, "C", "2026-10-18T08:00:00"));
		falsa.lembretes.add(item(4, "D", "amanhã"));
		falsa.lembretes.add(item(5, "E", "2026-10-18 11:00:00+00:00"));
		assertThat(volta()).isEqualTo(5);
		assertThat(reserva(1, "2026-10-18T11:00:00+00:00")).isNotNull();
		assertThat(reserva(2, "2026-10-18T11:00:00+00:00")).isNotNull();
		assertThat(reserva(3, "2026-10-18T11:00:00+00:00")).isNotNull();
		assertThat(reserva(4, "amanhã")).isNotNull();
		assertThat(reserva(5, "2026-10-18T11:00:00+00:00")).isNotNull();
	}

	// ------------------------------------------------------------------------------------------------------ CA11b.8

	static Stream<String> mesmaHoraDeOutroJeito() {
		return Stream.of("2026-10-18T08:00:00-03:00", "2026-10-18T11:00:00.000Z", "2026-10-18T11:00:00+00:00", "2026-10-18T08:00:00",
				"2026-10-18T14:00:00+03:00", "2026-10-18 11:00:00Z");
	}

	// port: test_ca19_5_mesma_hora_escrita_de_outro_jeito_nao_reenvia
	@ParameterizedTest
	@MethodSource("mesmaHoraDeOutroJeito")
	void ca11b_8_a_mesma_hora_escrita_de_outro_jeito_nao_reenvia(String outraForma) {
		falsa.lembretes.add(item());
		falsa.falhasMarcar.add(Resp.json(500, Map.of("erro", "interno")));
		volta();
		falsa.lembretes.clear();
		falsa.lembretes.add(item(7, "Pagar IPVA (vence hoje, alta)", outraForma));
		volta();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(reservas()).isEqualTo(1);
	}

	@Test
	void ca11b_8_a_mesma_pendencia_nos_dois_formatos_na_mesma_lista_envia_uma_vez() {
		falsa.lembretes.add(item(7, "Pagar IPVA", "2026-10-18T08:00:00-03:00"));
		falsa.lembretes.add(item(7, "Pagar IPVA", "2026-10-18T11:00:00Z"));
		assertThat(volta()).isEqualTo(1);
		assertThat(tentativas()).isEqualTo(1);
		assertThat(reservas()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
	}

	// port: test_ca19_5_mesma_pendencia_com_lembrete_mudado_sai_de_novo
	@Test
	void ca11b_8_a_mesma_pendencia_com_o_lembrete_mudado_sai_de_novo() {
		falsa.lembretes.add(item(7, "Pagar IPVA", LEMB));
		assertThat(volta()).isEqualTo(1);
		falsa.marcados.clear();
		falsa.lembretes.clear();
		falsa.lembretes.add(item(7, "Pagar IPVA", "2026-10-19T11:00:00Z"));
		assertThat(volta()).isEqualTo(1);
		assertThat(tentativas()).isEqualTo(2);
		assertThat(reservas()).isEqualTo(2);
	}

	// port: test_ca19_5_dois_itens_na_mesma_volta
	@Test
	void ca11b_8_dois_itens_na_mesma_volta_saem_na_ordem_da_lista() {
		falsa.lembretes.add(item(7, "Pagar IPVA", LEMB));
		falsa.lembretes.add(item(8, "Renovar CNH", "2026-10-18T12:00:00Z"));
		assertThat(volta()).isEqualTo(2);
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA", "Lembrete: Renovar CNH");
		assertThat(falsa.marcados).containsExactlyInAnyOrder(7L, 8L);
		assertThat(falsa.ordem).containsExactly("listar_lembretes", "envio:ok", "marcar:7", "envio:ok", "marcar:8");
	}

	// port: test_falha_certa_libera_e_a_proxima_volta_reenvia, test_desfechos_do_envio (FALHOU), test_canal_real_com_evolution_falhando
	@Test
	void ca11b_8_envio_recusado_400_libera_a_reserva_e_reenvia_na_proxima_volta() {
		falsa.lembretes.add(item());
		resultadosDeEnvio("400");
		assertThat(volta()).isZero();
		assertThat(reserva()).isNull();
		assertThat(marcacoesDeLembrete()).isZero();
		assertThat(avisos("Lembrete da pendência 7 não foi enviado; tento de novo na próxima volta")).isEqualTo(1);
		assertThat(mensagensEnviadas()).isZero();
		assertThat(volta()).isEqualTo(1);
		assertThat(tentativas()).isEqualTo(2);
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(mensagensEnviadas()).isEqualTo(1);
	}

	// port: test_falha_incerta_mantem_a_reserva_e_so_marca, test_desfechos_do_envio (INCERTO), test_envio_incerto_do_canal
	@Test
	void ca11b_8_envio_incerto_500_nao_reenvia_e_marca() {
		falsa.lembretes.add(item());
		resultadosDeEnvio("500");
		assertThat(volta()).isZero();
		var r = reserva();
		assertThat(r).isNotNull();
		assertThat(r.get("enviado_em")).isNull();
		assertThat(r.get("marcado_em")).isEqualTo(em(0));
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(avisos("Lembrete da pendência 7 sem desfecho no envio (pode ter saído): não reenvio, só marco na Central")).isEqualTo(1);
		// mesmo se a Central ainda listar (marcacao perdida), nao reenvia
		falsa.marcados.clear();
		volta();
		volta();
		assertThat(tentativas()).isEqualTo(1);
	}

	// o silencio da Evolution: o canal desiste (15 s de relogio real) e o envio fica incerto
	@Test
	void ca11b_8_envio_incerto_por_silencio_da_evolution_nao_reenvia_e_marca() {
		falsa.lembretes.add(item());
		resultadosDeEnvio("timeout");
		assertThat(volta()).isZero();
		assertThat(reserva()).isNotNull();
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(1);
	}

	// port: test_ca19_5_marcacao_falhando_varias_vezes_envia_uma_so
	@Test
	void ca11b_8_marcacao_falhando_varias_vezes_envia_uma_so_e_nunca_vaza_o_token() {
		falsa.lembretes.add(item());
		falsa.falhasMarcar.add(Resp.json(500, Map.of("erro", "interno", "mensagem", "x")));
		falsa.falhasMarcar.add(Resp.silencio());
		falsa.falhasMarcar.add(Resp.fechar());
		falsa.falhasMarcar.add(Resp.json(500, Map.of("erro", "interno", "mensagem", "falhou com Bearer " + TOKEN)));
		falsa.falhasMarcar.add(Resp.bytes(200, "text/html", "<html>x</html>".getBytes()));
		falsa.falhasMarcar.add(Resp.json(401, Map.of("erro", "token_invalido")));
		falsa.falhasMarcar.add(Resp.json(409, Map.of("erro", "conflito", "mensagem", "x")));
		for (int i = 0; i < 7; i++) {
			volta();
			assertThat(reserva().get("marcado_em")).as("volta " + i).isNull();
		}
		assertThat(tentativas()).isEqualTo(1);
		volta();
		assertThat(reserva().get("marcado_em")).isNotNull();
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(marcacoesDeLembrete()).isEqualTo(8);
		assertThat(tentativas()).isEqualTo(1);
	}

	// port: test_ca19_5_marcacao_404_conta_como_marcado
	@Test
	void ca11b_10_marcacao_404_grava_marcado_em_local_e_avisa() {
		falsa.lembretes.add(item());
		falsa.falhasMarcar.add(Resp.json(404, Map.of("erro", "nao_encontrado")));
		volta();
		assertThat(reserva().get("marcado_em")).isEqualTo(em(0));
		assertThat(avisos("Lembrete da pendência 7: a Central não acha mais a pendência")).isEqualTo(1);
	}

	static Stream<Arguments> falhasDaMarcacao() {
		return Stream.of(
				Arguments.of("timeout", (Supplier<Resp>) Resp::silencio,
						"Lembrete da pendência 7 enviado, mas não marcado na Central: A Central não respondeu em 1 s. Tente de novo daqui a pouco."),
				Arguments.of("queda", (Supplier<Resp>) Resp::fechar,
						"Lembrete da pendência 7 enviado, mas não marcado na Central: Não consegui falar com a Central agora. "
								+ "Tente de novo daqui a pouco."),
				Arguments.of("500", (Supplier<Resp>) () -> Resp.json(500, Map.of("erro", "interno", "mensagem", "Erro interno")),
						"Lembrete da pendência 7 enviado, mas não marcado na Central (HTTP 500): Erro interno"),
				Arguments.of("409", (Supplier<Resp>) () -> Resp.json(409, Map.of("erro", "conflito", "mensagem", "Conflito")),
						"Lembrete da pendência 7 enviado, mas não marcado na Central (HTTP 409): Conflito"),
				Arguments.of("401", (Supplier<Resp>) () -> Resp.json(401, Map.of("erro", "token_invalido")),
						"Lembrete da pendência 7 enviado, mas não marcado na Central (HTTP 401): A Central recusou o token do assistente "
								+ "(confira CENTRAL_TOKEN). Nada foi gravado."),
				Arguments.of("302", (Supplier<Resp>) () -> Resp.vazio(302).com("Location", "/login"),
						"Lembrete da pendência 7 enviado, mas não marcado na Central: A Central respondeu com redirecionamento (HTTP 302); "
								+ "nada foi feito. Confira CENTRAL_URL."));
	}

	// um timeout na marcacao e ErroCentral simples (nao incerto): so WARNING, nada mais; a proxima volta remarca
	@ParameterizedTest(name = "{0}")
	@MethodSource("falhasDaMarcacao")
	void ca11b_10_falha_na_marcacao_so_avisa_e_a_proxima_volta_remarca(String rotulo, Supplier<Resp> falha, String aviso) {
		falsa.lembretes.add(item());
		falsa.falhasMarcar.add(falha.get());
		assertThat(volta()).isEqualTo(1);
		assertThat(avisos(aviso)).as(String.join("\n", log.linhas())).isEqualTo(1);
		assertThat(reserva().get("marcado_em")).isNull();
		assertThat(reserva().get("enviado_em")).isNotNull();
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(reserva().get("marcado_em")).isNotNull();
	}

	// port: test_ca19_5_reinicio_entre_envio_e_marcacao, test_ca19_5_reinicio_no_meio_do_envio_nao_reenvia (reserva ja no banco)
	@Test
	void ca11b_8_reserva_com_enviado_em_e_marcacao_pendente_so_remarca() {
		semearReserva(7, LEMB_RESERVA, em(-20), em(-19), null);
		falsa.lembretes.add(item());
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(reserva().get("marcado_em")).isEqualTo(em(0));
		assertThat(log.tudo()).doesNotContain("reservado sem desfecho");
	}

	// port: test_reserva_sem_desfecho_conforme_a_idade
	@ParameterizedTest
	@ValueSource(longs = { 0, 10, 299, 300 })
	void ca11b_8_reserva_sem_desfecho_ate_300_s_e_ocupado_nao_envia_nem_marca(long idade) {
		semearReserva(7, LEMB_RESERVA, em(-idade), null, null);
		falsa.lembretes.add(item());
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(marcacoesDeLembrete()).isZero();
		assertThat(reserva().get("marcado_em")).isNull();
		assertThat(log.tem("WARNING", "reservado sem desfecho")).isFalse();
	}

	@ParameterizedTest
	@ValueSource(longs = { 301, 305, 3600 })
	void ca11b_8_reserva_sem_desfecho_ha_mais_de_300_s_so_marca_com_o_warning(long idade) {
		semearReserva(7, LEMB_RESERVA, em(-idade), null, null);
		falsa.lembretes.add(item());
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(avisos("Lembrete da pendência 7 reservado sem desfecho: marco na Central sem reenviar")).isEqualTo(1);
		assertThat(reserva().get("marcado_em")).isNotNull();
		assertThat(reserva().get("enviado_em")).isNull();
	}

	// o relogio andando: 299 s depois e ocupado, 301 s depois so marca (CA11b.8)
	@Test
	void ca11b_8_a_idade_da_reserva_acompanha_o_relogio_injetado() {
		semearReserva(7, LEMB_RESERVA, em(0), null, null);
		falsa.lembretes.add(item());
		relogio.avancar(Duration.ofSeconds(299));
		assertThat(volta()).isZero();
		assertThat(marcacoesDeLembrete()).isZero();
		relogio.avancar(Duration.ofSeconds(2));
		assertThat(volta()).isZero();
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(tentativas()).isZero();
	}

	// port: test_reserva_sobrevive_a_conversa_apagada_e_nao_reenvia (spec 34) e test_ca19_5_reinicio_entre_envio_e_marcacao
	@Test
	void ca11b_8_a_reserva_sobrevive_a_conversa_apagada_e_nao_reenvia() {
		falsa.lembretes.add(item());
		falsa.falhasMarcar.add(Resp.json(500, Map.of("erro", "interno")));
		assertThat(volta()).isEqualTo(1);
		jdbc.sql("DELETE FROM mensagem_enviada WHERE conversa_id = ?").param(dono.id()).update();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(dono.id()).update();
		dono = convDoDono();
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
	}

	// ------------------------------------------------------------------------------------------------------ CA11b.9

	static List<Object> itens(int n, int inicio) {
		var l = new ArrayList<Object>();
		for (int i = inicio; i < inicio + n; i++) {
			l.add(item(i, "T" + i, String.format("2026-10-18T10:%02d:00Z", i)));
		}
		return l;
	}

	// port: test_ca19_7_no_maximo_10_por_hora, test_constantes_da_rotina (10 por hora, 300 s no ca11b_8 e timeout no CentralTimeoutPadraoTest)
	@Test
	void ca11b_9_com_12_itens_novos_envia_10_adia_2_e_avisa_uma_vez_por_hora() {
		falsa.lembretes.addAll(itens(12, 1));
		assertThat(volta()).isEqualTo(10);
		assertThat(tentativas()).isEqualTo(10);
		assertThat(falsa.marcados).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L);
		assertThat(volta()).isZero();
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(10);
		assertThat(avisos("Lembretes da Central: 2 adiado(s) para a próxima hora, limite de 10 por hora")).isEqualTo(1);
		// uma hora a frente: a janela movel libera os 2
		relogio.avancar(Duration.ofSeconds(3605));
		assertThat(volta()).isEqualTo(2);
		assertThat(falsa.marcados).hasSize(12);
		assertThat(tentativas()).isEqualTo(12);
	}

	@Test
	void ca11b_9_depois_de_uma_hora_o_aviso_de_adiados_volta_com_a_nova_contagem() {
		falsa.lembretes.addAll(itens(25, 1));
		assertThat(volta()).isEqualTo(10);
		relogio.avancar(Duration.ofSeconds(3605));
		assertThat(volta()).isEqualTo(10);
		assertThat(avisos("Lembretes da Central: 15 adiado(s) para a próxima hora, limite de 10 por hora")).isEqualTo(1);
		assertThat(avisos("Lembretes da Central: 5 adiado(s) para a próxima hora, limite de 10 por hora")).isEqualTo(1);
	}

	// port: test_desfecho_adiado_com_o_limite_cheio
	@Test
	void ca11b_9_com_10_reservas_na_ultima_hora_o_item_novo_e_adiado_sem_reservar() {
		for (int i = 0; i < 10; i++) {
			semearReserva(100 + i, "K", em(-10), em(-9), em(-9));
		}
		falsa.lembretes.add(item());
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(reserva()).isNull();
		assertThat(avisos("Lembretes da Central: 1 adiado(s) para a próxima hora, limite de 10 por hora")).isEqualTo(1);
	}

	// port: test_ca19_7_limite_vale_depois_de_reiniciar
	@Test
	void ca11b_9_o_limite_vale_depois_de_reiniciar_porque_a_contagem_vem_do_banco() {
		falsa.lembretes.addAll(itens(10, 1));
		assertThat(volta()).isEqualTo(10);
		falsa.marcados.clear();
		falsa.lembretes.clear();
		falsa.lembretes.addAll(itens(10, 1));
		falsa.lembretes.addAll(itens(3, 20));
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(10);
	}

	// port: test_ca19_7_falha_certa_nao_gasta_o_limite
	@Test
	void ca11b_9_falha_certa_nao_gasta_o_limite() {
		falsa.lembretes.addAll(itens(10, 1));
		resultadosDeEnvio("400", "400", "400", "400", "400", "400", "400", "400", "400", "400");
		assertThat(volta()).isZero();
		assertThat(reservas()).isZero();
		assertThat(volta()).isEqualTo(10);
	}

	// port: test_ca19_7_incerto_conta_no_limite
	@Test
	void ca11b_9_incerto_conta_no_limite() {
		falsa.lembretes.addAll(itens(12, 1));
		resultadosDeEnvio("500", "500", "500", "500", "500", "500", "500", "500", "500", "500");
		volta();
		assertThat(tentativas()).isEqualTo(10);
		volta();
		assertThat(tentativas()).isEqualTo(10);
	}

	// port: test_ca19_7_ja_enviado_nao_e_barrado_pelo_limite
	@Test
	void ca11b_9_o_que_ja_saiu_continua_marcando_com_o_limite_cheio() {
		falsa.lembretes.addAll(itens(10, 1));
		for (int i = 0; i < 10; i++) {
			falsa.falhasMarcar.add(Resp.json(500, Map.of("erro", "interno")));
		}
		volta();
		assertThat(falsa.marcados).isEmpty();
		volta();
		assertThat(falsa.marcados).hasSize(10);
		assertThat(tentativas()).isEqualTo(10);
	}

	// ----------------------------------------------------------------------------------------------------- CA11b.10

	static Stream<Arguments> centralForaDoAr() {
		return Stream.of(
				Arguments.of("timeout", (Supplier<Resp>) Resp::silencio,
						"Lembretes da Central: A Central não respondeu em 1 s. Tente de novo daqui a pouco."),
				Arguments.of("queda", (Supplier<Resp>) Resp::fechar,
						"Lembretes da Central: Não consegui falar com a Central agora. Tente de novo daqui a pouco."),
				Arguments.of("500", (Supplier<Resp>) () -> Resp.json(500, Map.of("erro", "interno", "mensagem", "Erro interno")),
						"Lembretes da Central: HTTP 500 (Erro interno)"),
				Arguments.of("html", (Supplier<Resp>) () -> Resp.bytes(200, "text/html", "<html>x</html>".getBytes()),
						"Lembretes da Central: A Central devolveu uma resposta ilegível (HTTP 200)."),
				Arguments.of("lista", (Supplier<Resp>) () -> Resp.jsonCru(200, "[1,2]".getBytes()),
						"Lembretes da Central: A Central devolveu uma resposta ilegível (HTTP 200)."),
				Arguments.of("401", (Supplier<Resp>) () -> Resp.json(401, Map.of("erro", "token_invalido")),
						"Lembretes da Central: HTTP 401 (A Central recusou o token do assistente (confira CENTRAL_TOKEN). Nada foi gravado.)"),
				Arguments.of("302", (Supplier<Resp>) () -> Resp.vazio(302).com("Location", "/login"),
						"Lembretes da Central: A Central respondeu com redirecionamento (HTTP 302); nada foi feito. Confira CENTRAL_URL."));
	}

	// port: test_ca19_7_central_fora_do_ar_nao_derruba
	@ParameterizedTest(name = "{0}")
	@MethodSource("centralForaDoAr")
	void ca11b_10_central_fora_do_ar_da_o_warning_sem_o_token_devolve_0_e_volta_ao_normal(String rotulo, Supplier<Resp> falha, String aviso) {
		falsa.falhasGetLembretes.add(falha.get());
		falsa.lembretes.add(item());
		assertThat(volta()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(reservas()).isZero();
		assertThat(avisos(aviso)).as(String.join("\n", log.linhas())).isEqualTo(1);
		assertThat(volta()).isEqualTo(1);
	}

	@Test
	void ca11b_10_ecoar_o_token_na_mensagem_de_erro_nao_leva_o_token_ao_log() {
		falsa.falhasGetLembretes.add(Resp.json(500, Map.of("erro", "interno", "mensagem", "falhou com Bearer " + TOKEN)));
		falsa.falhasGetLembretes.add(Resp.json(500, Map.of("erro", "interno", "mensagem", "falhou com " + TOKEN)));
		assertThat(volta()).isZero();
		assertThat(volta()).isZero();
		assertThat(avisos("Lembretes da Central: HTTP 500 (")).isEqualTo(2);
		assertThat(log.tudo()).doesNotContain(TOKEN);
		assertThat(logCompleto.tudo()).doesNotContain(TOKEN);
	}

	// port: test_ca19_7_central_fora_do_ar_nao_derruba (conexao recusada: a porta fechada esta em RotinaCentralRecusadaTest)
	@Test
	void ca11b_10_a_central_lenta_demais_nao_trava_a_volta_alem_do_timeout() {
		falsa.falhasGetLembretes.add(Resp.silencio());
		long inicio = System.nanoTime();
		assertThat(volta()).isZero();
		assertThat((System.nanoTime() - inicio) / 1e9).isLessThan(8.0);
	}

	// port: test_excecao_num_item_nao_segura_os_outros_nem_perde_o_lembrete
	@Test
	void ca11b_10_excecao_num_item_nao_segura_os_outros_e_o_item_sai_na_proxima_volta() {
		jdbc.sql("CREATE TRIGGER trava_item_7 BEFORE INSERT ON central_lembrete WHEN NEW.pendencia_id = 7 "
				+ "BEGIN SELECT RAISE(ABORT, 'banco travou " + TOKEN + "'); END").update();
		try {
			falsa.lembretes.add(item(7, "Pagar IPVA", LEMB));
			falsa.lembretes.add(item(8, "Renovar CNH", LEMB));
			assertThat(volta()).isEqualTo(1);
			assertThat(textos()).containsExactly("Lembrete: Renovar CNH");
			assertThat(log.linhas().stream().filter(l -> l.startsWith("WARNING Lembrete da pendência 7: falha (")).count()).isEqualTo(1);
			assertThat(log.tudo()).doesNotContain(TOKEN);
			assertThat(reserva(7, LEMB_RESERVA)).isNull();
		}
		finally {
			jdbc.sql("DROP TRIGGER IF EXISTS trava_item_7").update();
		}
		assertThat(volta()).isEqualTo(1);
		assertThat(textos()).containsExactly("Lembrete: Renovar CNH", "Lembrete: Pagar IPVA (vence hoje, alta)");
	}

	// port: test_excecao_ao_gravar_o_enviado_nao_reenvia
	@Test
	void ca11b_10_excecao_ao_gravar_o_enviado_nao_reenvia() {
		jdbc.sql("CREATE TRIGGER trava_enviado BEFORE UPDATE OF enviado_em ON central_lembrete WHEN NEW.enviado_em IS NOT NULL "
				+ "BEGIN SELECT RAISE(ABORT, 'disco cheio'); END").update();
		try {
			falsa.lembretes.add(item());
			volta();
		}
		finally {
			jdbc.sql("DROP TRIGGER IF EXISTS trava_enviado").update();
		}
		for (int i = 0; i < 3; i++) {
			volta();
		}
		assertThat(tentativas()).isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(305));
		volta();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}

	// D8: id acima de 2^63-1 falha o item com o mesmo nome no WARNING (OverflowError) e os outros seguem
	// port: test_id_gigante_da_central_nao_segura_os_outros
	@ParameterizedTest
	@ValueSource(strings = { "1180591620717411303424", "9223372036854775808", "99999999999999999999999999" })
	void ca11b_10_id_acima_de_2_63_menos_1_falha_o_item_com_overflowerror_e_nao_segura_os_outros(String id) {
		var gigante = item();
		gigante.put("id", new BigInteger(id));
		falsa.lembretes.add(gigante);
		falsa.lembretes.add(item(8, "Renovar CNH", LEMB));
		assertThat(volta()).isEqualTo(1);
		assertThat(textos()).containsExactly("Lembrete: Renovar CNH");
		assertThat(log.linhas().stream().filter(l -> l.startsWith("WARNING Lembrete da pendência " + id + ": falha (OverflowError)")).count())
			.as(String.join("\n", log.linhas())).isEqualTo(1);
		assertThat(reservas()).isEqualTo(1);
	}

	@Test
	void ca11b_10_o_maior_id_valido_2_63_menos_1_envia_e_marca_no_caminho_certo() {
		falsa.lembretes.add(item(Long.MAX_VALUE, "Enorme", LEMB));
		assertThat(volta()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(Long.MAX_VALUE);
		assertThat(central.pedidos("POST", "/lembrete-enviado").getFirst().caminho())
			.isEqualTo(PREFIXO + "/pendencias/9223372036854775807/lembrete-enviado");
	}

	// port: test_ca34_5_excecao_inesperada_nos_lembretes_nao_impede_a_revisao
	// D8: a data que estoura o datetime na conversao para UTC derruba a volta dos lembretes (fora do try por item)
	@ParameterizedTest
	@ValueSource(strings = { "9999-12-31T23:59:59-03:00", "0001-01-01T00:00:00+03:00" })
	void ca11b_10_lembrarEm_que_estoura_o_datetime_derruba_a_volta_dos_lembretes_mas_as_revisoes_rodam(String estoura) {
		falsa.lembretes.add(item(1, "Antes", LEMB));
		var ruim = item(2, "Estoura", estoura);
		falsa.lembretes.add(ruim);
		falsa.lembretes.add(item(3, "Depois", LEMB));
		falsa.pendentes.add(rev());
		assertThatThrownBy(this::volta).isInstanceOf(RuntimeException.class);
		// os itens anteriores ja saíram; o seguinte nao
		assertThat(textos()).containsExactly("Lembrete: Antes");
		assertThat(locks.quantos()).isZero();
		// a volta da rotina: o ERROR dos lembretes e as revisoes seguem
		voltaCompleta();
		assertThat(log.tem("ERROR", "Falha ao verificar os lembretes da Central")).isTrue();
		assertThat(textos()).contains(TEXTO_REV);
		assertThat(falsa.marcadas).containsExactly("2026-09");
	}

	// port: test_desfecho_ocupado_quando_reservado_dentro_do_lock, test_ca34_2_tratar_a_mesma_revisao_ao_mesmo_tempo
	// Outra volta reserva ENTRE a conferencia (sem reserva) e o lock: o INSERT ... ON CONFLICT DO NOTHING da OCUPADO, sem envio.
	@Test
	void ca11b_8_reserva_feita_por_outra_volta_entre_a_conferencia_e_o_lock_da_ocupado_sem_envio() throws Exception {
		falsa.lembretes.add(item());
		var segurando = new java.util.concurrent.CountDownLatch(1);
		var soltar = new java.util.concurrent.CountDownLatch(1);
		var donoDoLock = Thread.ofVirtual().start(() -> locks.comLock(idPrincipal, DONO, () -> {
			segurando.countDown();
			await(soltar);
			return null;
		}));
		assertThat(segurando.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
		var resultado = new java.util.concurrent.atomic.AtomicInteger(-1);
		var volta = Thread.ofVirtual().start(() -> resultado.set(volta()));
		aguardar(() -> consultasDeLembrete() == 1, 10);
		dormir(300);
		assertThat(reservas()).as("a volta esta esperando o lock, sem reservar").isZero();
		// "outra volta" reservou nesse meio tempo
		semearReserva(7, LEMB_RESERVA, em(0), null, null);
		soltar.countDown();
		volta.join(20_000);
		donoDoLock.join(5_000);
		assertThat(resultado.get()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(marcacoesDeLembrete()).isZero();
		assertThat(reserva().get("enviado_em")).isNull();
	}

	static Stream<Arguments> excecoesDoEnvio() {
		// modo da Evolution falsa -> a falha e certa (nao saiu: libera) ou incerta (pode ter saido: fica e marca)
		return Stream.of(Arguments.of("400", true), Arguments.of("404", true), Arguments.of("500", false), Arguments.of("recusada", false),
				Arguments.of("302", true));
	}

	// 2xx sem key.id valido e ok sem id (spec 08, CA08.4): ENVIADO, e o lembrete nao sai de novo
	@ParameterizedTest
	@ValueSource(strings = { "sem_key_id", "key_vazio", "key_numerico", "nao_json" })
	void ca11b_8_resposta_2xx_sem_key_id_e_ok_enviado_e_nao_reenvia(String modo) {
		falsa.lembretes.add(item());
		resultadosDeEnvio(modo);
		assertThat(volta()).isEqualTo(1);
		assertThat(reserva().get("enviado_em")).isNotNull();
		assertThat(falsa.marcados).containsExactly(7L);
		falsa.marcados.clear();
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(1);
	}

	// port: test_excecao_do_envio_segue_a_regra_pelo_tipo, test_canal_real_com_evolution_falhando, test_envio_incerto_do_canal
	@ParameterizedTest
	@MethodSource("excecoesDoEnvio")
	void ca11b_8_falha_do_envio_segue_a_regra_certa_libera_incerta_fica_e_marca(String modo, boolean certa) {
		falsa.lembretes.add(item());
		resultadosDeEnvio(modo);
		assertThat(volta()).isZero();
		if (certa) {
			assertThat(reserva()).isNull();
			assertThat(marcacoesDeLembrete()).isZero();
			assertThat(volta()).isEqualTo(1);
			assertThat(tentativas()).isEqualTo(2);
		}
		else {
			assertThat(reserva()).isNotNull();
			assertThat(falsa.marcados).containsExactly(7L);
			volta();
			assertThat(tentativas()).isEqualTo(1);
		}
		assertThat(locks.quantos()).isZero();
	}

	// port: test_envio_incerto_fora_da_comparacao_e_ok_nao_e_incerto
	@Test
	void ca11b_8_o_envio_incerto_fica_fora_da_comparacao_do_envio() {
		var incerto = new br.com.confirmia.assistente.canal.Envio(false, null, true, false);
		assertThat(incerto).isEqualTo(new br.com.confirmia.assistente.canal.Envio(false, null));
		assertThat(new br.com.confirmia.assistente.canal.Envio(false, null).incerto()).isFalse();
	}

	// port: test_envio_de_outro_perfil_e_falha_certa
	@Test
	void ca11b_8_envio_por_instancia_do_outro_perfil_e_falha_certa_sem_chamar_a_evolution() {
		var numero = new br.com.confirmia.assistente.canal.NumeroDoCanal(idPrincipal, "atend-x", TELEFONE_DO_BOT, null, true, "conectado");
		var envio = canais.doNumero(numero).enviarTexto(DONO, "oi", null);
		assertThat(envio.ok()).isFalse();
		assertThat(envio.incerto()).isFalse();
		assertThat(evo.chamadas("sendtext")).isEmpty();
	}

	// port: test_parar_ligado_nao_comeca_nenhum_item
	@Test
	void ca11b_13_parar_ligado_antes_da_volta_nao_comeca_nenhum_item() {
		falsa.lembretes.add(item());
		var parar = new AtomicBoolean(true);
		assertThat(lembretes.verificarUmaVez(parar)).isZero();
		assertThat(tentativas()).isZero();
		assertThat(reservas()).isZero();
	}

	// port: test_ca34_5_parar_no_meio_da_volta_termina_a_atual_e_nao_comeca_outra (versao dos lembretes)
	@Test
	void ca11b_13_parar_no_meio_da_volta_termina_o_item_atual_e_nao_comeca_outro() {
		falsa.lembretes.add(item(1, "A", LEMB));
		falsa.lembretes.add(item(2, "B", LEMB));
		falsa.lembretes.add(item(3, "C", LEMB));
		var parar = new AtomicBoolean();
		evo.antesDeResponderSendText((p, id) -> parar.set(true));
		assertThat(lembretes.verificarUmaVez(parar)).isEqualTo(1);
		assertThat(textos()).containsExactly("Lembrete: A");
		assertThat(falsa.marcados).containsExactly(1L);
		assertThat(reserva(2, LEMB_RESERVA)).isNull();
	}

	// D4/CA11b.1: campos do item que tentam desviar o destino sao ignorados
	@Test
	void ca11b_1_campos_que_tentam_desviar_o_destino_sao_ignorados() {
		conv(OUTRO);
		var i = item();
		i.put("jid", OUTRO);
		i.put("conversa_id", 999);
		i.put("numero", OUTRO);
		i.put("number", OUTRO);
		i.put("instancia", "beta");
		falsa.lembretes.add(i);
		assertThat(volta()).isEqualTo(1);
		assertThat(todosOsEnvios()).hasSize(1);
		assertThat(todosOsEnvios().getFirst().number()).isEqualTo(DONO);
		assertThat(num(reserva().get("conversa_id"))).isEqualTo(dono.id());
		assertThat(contar("mensagem_enviada", "conversa_id <> ?", dono.id())).isZero();
	}

	private static void await(java.util.concurrent.CountDownLatch l) {
		try {
			l.await(60, java.util.concurrent.TimeUnit.SECONDS);
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
		}
	}
}
