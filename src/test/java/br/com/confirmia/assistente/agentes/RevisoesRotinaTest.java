package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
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
 * CA11b.11 (D8, central.py:1328-1491): a rotina das revisoes do mes, uma consulta por {@code RevisoesDaCentral#verificarUmaVez}.
 * Janela das 08:00 as 21:59 de Sao Paulo pelo Clock, 600 s pelo Monotonico, 3 envios novos por consulta, ordem por
 * (competencia, geradaEm) em pontos de codigo, e o envio igual ao dos lembretes (CA11b.7 e CA11b.8) com
 * {@code POST /revisoes/<c>/enviada}. Tudo no loopback.
 *
 * <p>
 * Textos de log esperados (iguais ao Python): {@code Revisões da Central: <msg>}, {@code Revisões da Central: HTTP <n> (<texto>)},
 * {@code Revisões da Central: a resposta não é uma lista}, {@code Revisões da Central: item sem competência AAAA-MM ou sem
 * geradaEm ignorado}, {@code Revisão da Central veio sem texto: não enviada nem marcada}, {@code Revisão <c>: o envio falhou com
 * <Nome>}, {@code Revisão <c> enviada, mas não marcada na Central: <msg>}, {@code Revisão <c> enviada, mas não marcada na Central
 * (HTTP <n>): <texto>}, {@code Revisão <c>: a Central não acha mais a revisão}, {@code Revisão <c> reservada sem desfecho: marco na
 * Central sem reenviar}, {@code Revisão <c> não foi enviada; tento de novo na próxima consulta}, {@code Revisão <c> sem desfecho
 * no envio (pode ter saído): não reenvio, só marco na Central}, {@code Revisão <c>: falha (<Nome>): <msg sem token>}.
 */
@Timeout(600)
class RevisoesRotinaTest extends BaseDaRotina {

	static final String ITEM_REV_IGNORADO = "Revisões da Central: item sem competência AAAA-MM ou sem geradaEm ignorado";
	static final String SEM_TEXTO = "Revisão da Central veio sem texto: não enviada nem marcada";

	private void proxima() {
		relogio.avancar(Duration.ofSeconds(600));
	}

	private void em(int hora, int minuto) {
		relogio.definir(LocalDateTime.of(2026, 10, 12, hora, minuto));
	}

	// ------------------------------------------------------------------------------------------------ CA11b.11: envio

	// port: test_ca34_1_envia_sob_o_lock_grava_mensagem_enviada_e_marca
	@Test
	void ca11b_11_envia_sob_o_lock_grava_mensagem_enviada_e_marca_sem_chave() {
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(textos()).containsExactly(TEXTO_REV);
		assertThat(todosOsEnvios().getFirst().number()).isEqualTo(DONO);
		var linhas = jdbc.sql("SELECT wa_msg_id, conversa_id FROM mensagem_enviada").query().listOfRows();
		assertThat(linhas).hasSize(1);
		assertThat(num(linhas.getFirst().get("conversa_id"))).isEqualTo(dono.id());
		assertThat(falsa.ordem).containsExactly("listar_rev", "envio:ok", "marcar_rev:2026-09");
		var m = central.pedidos("POST", "/enviada").getFirst();
		assertThat(m.caminho()).isEqualTo(PREFIXO + "/revisoes/2026-09/enviada");
		assertThat(m.corpo()).isEmpty();
		assertThat(m.temHeader("idempotency-key")).isFalse();
		assertThat(m.header("authorization")).isEqualTo("Bearer " + TOKEN);
		var r = reservaRev();
		assertThat(num(r.get("conversa_id"))).isEqualTo(dono.id());
		assertThat(r.get("reservado_em")).isEqualTo(em(0));
		assertThat(r.get("enviado_em")).isEqualTo(em(0));
		assertThat(r.get("marcado_em")).isEqualTo(em(0));
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}

	// port: test_ca34_1_a_reserva_e_gravada_antes_do_envio
	@Test
	void ca11b_11_a_reserva_e_gravada_antes_do_envio_com_o_lock_e_a_trava_seguros() {
		var vistos = new java.util.concurrent.CopyOnWriteArrayList<String>();
		evo.antesDeResponderSendText((p, id) -> {
			vistos.add("lock=" + locks.ocupado(idPrincipal, DONO));
			vistos.add("trava=" + travas.emCurso().stream().anyMatch(e -> e.jid().equals(DONO) && e.texto().equals(TEXTO_REV)));
			var linhas = jdbc.sql("SELECT competencia, gerada_em, enviado_em FROM central_revisao").query().listOfRows();
			vistos.add("reservas=" + linhas.size() + ":" + linhas.getFirst().get("competencia") + ":" + linhas.getFirst().get("gerada_em")
					+ ":" + linhas.getFirst().get("enviado_em"));
		});
		falsa.pendentes.add(rev());
		voltaRev();
		assertThat(vistos).containsExactly("lock=true", "trava=true", "reservas=1:2026-09:" + GERADA + ":null");
	}

	// port: test_ca34_1_consulta_a_pendentes_usa_get_com_timeout_da_central
	@Test
	void ca11b_11_a_consulta_e_um_get_sem_query_nem_chave() {
		voltaRev();
		assertThat(central.pedidos()).hasSize(1);
		var c = primeiroPedido();
		assertThat(c.metodo()).isEqualTo("GET");
		assertThat(c.caminho()).isEqualTo(PREFIXO + "/revisoes/pendentes");
		assertThat(c.query()).isEmpty();
		assertThat(c.temHeader("idempotency-key")).isFalse();
	}

	// port: test_ca34_1_so_a_conversa_do_dono_recebe, test_ca34_1_envia_ao_numero_principal
	@Test
	void ca11b_11_so_a_conversa_do_dono_no_numero_principal_recebe() {
		long beta = numeroBeta();
		convNoNumero(beta, DONO);
		var outra = conv(OUTRO);
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(todosOsEnvios()).hasSize(1);
		assertThat(todosOsEnvios().getFirst().instancia()).isEqualTo(principal());
		assertThat(contar("mensagem_enviada", "conversa_id = ?", outra.id())).isZero();
		assertThat(num(reservaRev().get("conversa_id"))).isEqualTo(dono.id());
		assertThat(evo.chamadas("sendtext").stream().map(p -> p.caminho()).toList()).containsOnly("/message/sendText/" + principal());
	}

	// port: test_ca34_1_texto_enorme_com_emoji_vai_inteiro, test_ca34_1_acima_de_1500_envia_mesmo_assim
	@ParameterizedTest
	@ValueSource(strings = { "Revisão 😀 ação ‮👨‍👩‍👧 مرحبا\nlinha\n", "R", "x" })
	void ca11b_11_texto_com_emoji_e_acima_de_1500_vai_inteiro(String base) {
		String texto = (base.repeat(400)).strip();
		falsa.pendentes.add(rev("2026-09", texto));
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(textos()).containsExactly(texto);
		assertThat(falsa.marcadas).containsExactly("2026-09");
	}

	// port: test_ca34_1_texto_vai_sem_prefixo_nem_sufixo
	@Test
	void ca11b_11_o_texto_vai_sem_prefixo_nem_sufixo_so_aparado_nas_pontas() {
		falsa.pendentes.add(rev("2026-09", GERADA, "   Revisão de setembro (atualizada)\nsaldo 1\n\nfim \n", true));
		voltaRev();
		assertThat(textos()).containsExactly("Revisão de setembro (atualizada)\nsaldo 1\n\nfim");
	}

	// ------------------------------------------------------------------------------------------------ CA11b.11 / .8: nada sai duas vezes

	// port: test_ca34_2_depois_de_marcada_a_central_nao_lista_e_nada_sai
	@Test
	void ca11b_8_revisao_depois_de_marcada_nao_sai_de_novo() {
		falsa.pendentes.add(rev());
		voltaRev();
		proxima();
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(consultasDeRevisao()).isEqualTo(2);
	}

	// port: test_ca34_2_central_continua_listando_a_enviada_so_marca_de_novo
	@Test
	void ca11b_8_se_a_central_continua_listando_a_enviada_so_marca_de_novo() {
		falsa.pendentes.add(rev());
		falsa.falhasMarcarRev.add(Resp.json(500, Map.of("erro", "interno")));
		voltaRev();
		assertThat(reservaRev().get("marcado_em")).isNull();
		proxima();
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcadas).containsExactly("2026-09");
		assertThat(reservaRev().get("marcado_em")).isNotNull();
	}

	// port: test_ca34_2_marcacao_falhando_varias_vezes_envia_uma_so
	@Test
	void ca11b_8_marcacao_de_revisao_falhando_varias_vezes_envia_uma_so_sem_vazar_o_token() {
		falsa.pendentes.add(rev());
		falsa.falhasMarcarRev.add(Resp.json(500, Map.of("erro", "interno")));
		falsa.falhasMarcarRev.add(Resp.silencio());
		falsa.falhasMarcarRev.add(Resp.fechar());
		falsa.falhasMarcarRev.add(Resp.json(500, Map.of("erro", "interno", "mensagem", "falhou com Bearer " + TOKEN)));
		falsa.falhasMarcarRev.add(Resp.bytes(200, "text/html", "<html>x</html>".getBytes()));
		falsa.falhasMarcarRev.add(Resp.json(401, Map.of("erro", "token_invalido")));
		falsa.falhasMarcarRev.add(Resp.json(422, Map.of("erro", "regra_negocio", "mensagem", "x")));
		for (int i = 0; i < 7; i++) {
			voltaRev();
			assertThat(reservaRev().get("marcado_em")).as("consulta " + i).isNull();
			proxima();
		}
		assertThat(tentativas()).isEqualTo(1);
		voltaRev();
		assertThat(reservaRev().get("marcado_em")).isNotNull();
		assertThat(falsa.marcadas).containsExactly("2026-09");
		assertThat(marcacoesDeRevisao()).isEqualTo(8);
		assertThat(tentativas()).isEqualTo(1);
	}

	static Stream<Arguments> falhasDaMarcacaoDeRevisao() {
		return Stream.of(
				Arguments.of((Supplier<Resp>) Resp::silencio,
						"Revisão 2026-09 enviada, mas não marcada na Central: A Central não respondeu em 1 s. Tente de novo daqui a pouco."),
				Arguments.of((Supplier<Resp>) () -> Resp.json(500, Map.of("erro", "interno", "mensagem", "Erro interno")),
						"Revisão 2026-09 enviada, mas não marcada na Central (HTTP 500): Erro interno"),
				Arguments.of((Supplier<Resp>) () -> Resp.json(409, Map.of("erro", "conflito", "mensagem", "Conflito")),
						"Revisão 2026-09 enviada, mas não marcada na Central (HTTP 409): Conflito"),
				Arguments.of((Supplier<Resp>) Resp::fechar,
						"Revisão 2026-09 enviada, mas não marcada na Central: Não consegui falar com a Central agora. Tente de novo daqui a pouco."));
	}

	@ParameterizedTest
	@MethodSource("falhasDaMarcacaoDeRevisao")
	void ca11b_10_falha_na_marcacao_da_revisao_so_avisa_e_a_proxima_consulta_remarca(Supplier<Resp> falha, String aviso) {
		falsa.pendentes.add(rev());
		falsa.falhasMarcarRev.add(falha.get());
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(avisos(aviso)).as(String.join("\n", log.linhas())).isEqualTo(1);
		assertThat(reservaRev().get("enviado_em")).isNotNull();
		assertThat(reservaRev().get("marcado_em")).isNull();
		proxima();
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcadas).containsExactly("2026-09");
	}

	// port: test_ca34_2_marcacao_404_conta_como_marcado
	@Test
	void ca11b_10_marcacao_404_da_revisao_grava_marcado_em_e_avisa() {
		falsa.pendentes.add(rev());
		falsa.falhasMarcarRev.add(Resp.json(404, Map.of("erro", "revisao_inexistente")));
		voltaRev();
		assertThat(reservaRev().get("marcado_em")).isEqualTo(em(0));
		assertThat(avisos("Revisão 2026-09: a Central não acha mais a revisão")).isEqualTo(1);
	}

	// port: test_ca34_2_reinicio_entre_o_envio_e_a_marcacao
	@Test
	void ca11b_8_reserva_com_enviado_em_so_marca_sem_reenviar() {
		semearReservaRev("2026-09", GERADA, em(-30), em(-29), null);
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(falsa.marcadas).containsExactly("2026-09");
		assertThat(reservaRev().get("marcado_em")).isNotNull();
	}

	// port: test_ca34_2_reserva_recente_sem_desfecho_e_pulada, test_ca34_2_borda_do_prazo_de_um_envio, test_ca34_2_reinicio_no_meio_do_envio_nao_reenvia
	@ParameterizedTest
	@ValueSource(longs = { 0, 10, 299, 300 })
	void ca11b_8_reserva_de_revisao_sem_desfecho_ate_300_s_e_ocupado(long idade) {
		semearReservaRev("2026-09", GERADA, em(-idade), null, null);
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(marcacoesDeRevisao()).isZero();
		assertThat(log.tem("WARNING", "reservada sem desfecho")).isFalse();
	}

	@ParameterizedTest
	@ValueSource(longs = { 301, 305, 7200 })
	void ca11b_8_reserva_de_revisao_sem_desfecho_ha_mais_de_300_s_so_marca_com_o_warning(long idade) {
		semearReservaRev("2026-09", GERADA, em(-idade), null, null);
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(falsa.marcadas).containsExactly("2026-09");
		assertThat(avisos("Revisão 2026-09 reservada sem desfecho: marco na Central sem reenviar")).isEqualTo(1);
	}

	// port: test_ca34_2_falha_incerta_nao_reenvia_e_marca, test_ca34_2_falha_incerta_e_marcacao_falhando_continua_sem_reenviar
	@Test
	void ca11b_8_revisao_com_envio_incerto_500_nao_reenvia_e_marca() {
		falsa.pendentes.add(rev());
		resultadosDeEnvio("500");
		falsa.falhasMarcarRev.add(Resp.json(500, Map.of("erro", "interno")));
		assertThat(voltaRev()).isZero();
		assertThat(reservaRev()).isNotNull();
		assertThat(reservaRev().get("enviado_em")).isNull();
		assertThat(avisos("Revisão 2026-09 sem desfecho no envio (pode ter saído): não reenvio, só marco na Central")).isEqualTo(1);
		for (int i = 0; i < 3; i++) {
			proxima();
			voltaRev();
		}
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcadas).containsExactly("2026-09");
	}

	// port: test_ca34_2_falha_certa_desfaz_a_reserva_e_a_proxima_consulta_envia, test_ca34_2_excecao_do_canal_certa_ou_incerta
	@Test
	void ca11b_8_revisao_com_envio_recusado_400_libera_a_reserva_e_a_proxima_consulta_envia() {
		falsa.pendentes.add(rev());
		resultadosDeEnvio("400");
		assertThat(voltaRev()).isZero();
		assertThat(reservaRev()).isNull();
		assertThat(marcacoesDeRevisao()).isZero();
		assertThat(avisos("Revisão 2026-09 não foi enviada; tento de novo na próxima consulta")).isEqualTo(1);
		proxima();
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(tentativas()).isEqualTo(2);
		assertThat(falsa.marcadas).containsExactly("2026-09");
	}

	// port: test_ca34_2_item_repetido_na_mesma_lista_sai_uma_vez
	@Test
	void ca11b_8_item_repetido_na_mesma_lista_sai_uma_vez() {
		falsa.pendentes.add(rev());
		falsa.pendentes.add(rev());
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(tentativas()).isEqualTo(1);
		assertThat(reservasRev()).isEqualTo(1);
	}

	// port: test_ca34_2_duas_voltas_concorrentes_enviam_uma_vez, test_ca34_2_tratar_a_mesma_revisao_ao_mesmo_tempo
	@Test
	void ca11b_8_voltas_concorrentes_de_revisao_enviam_uma_vez() throws Exception {
		falsa.pendentes.add(rev());
		resultadosDeEnvio("ok@100", "ok@100", "ok@100", "ok@100");
		var largada = new CountDownLatch(1);
		var fios = new ArrayList<Thread>();
		for (int i = 0; i < 4; i++) {
			fios.add(Thread.ofVirtual().start(() -> {
				try {
					largada.await();
				}
				catch (InterruptedException e) {
					return;
				}
				voltaRev();
			}));
		}
		largada.countDown();
		for (Thread t : fios) {
			t.join(30_000);
		}
		assertThat(tentativas()).isEqualTo(1);
		assertThat(mensagensEnviadas()).isEqualTo(1);
		assertThat(falsa.marcadas).containsExactly("2026-09");
		assertThat(locks.quantos()).isZero();
	}

	// ----------------------------------------------------------------------------------------------- regerada

	// port: test_ca34_3_regerada_sai_de_novo
	@Test
	void ca11b_11_revisao_regerada_com_gerada_em_novo_sai_de_novo() {
		falsa.pendentes.add(rev());
		voltaRev();
		assertThat(falsa.marcadas).containsExactly("2026-09");
		falsa.marcadas.clear();
		String nova = "2026-10-20T15:00:00Z";
		falsa.pendentes.clear();
		falsa.pendentes.add(rev("2026-09", nova, "Revisão de setembro (atualizada)\nsaldo 2.000", true));
		proxima();
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(textos()).containsExactly(TEXTO_REV, "Revisão de setembro (atualizada)\nsaldo 2.000");
		assertThat(reservaRev("2026-09", nova).get("marcado_em")).isNotNull();
		assertThat(reservaRev().get("marcado_em")).isNotNull();
		assertThat(reservasRev()).isEqualTo(2);
	}

	// port: test_ca34_3_a_mesma_geracao_nao_sai_de_novo_mesmo_listada_outra_vez
	@Test
	void ca11b_11_a_mesma_geracao_listada_outra_vez_nao_sai_de_novo() {
		falsa.pendentes.add(rev());
		voltaRev();
		falsa.marcadas.clear();
		for (int i = 0; i < 3; i++) {
			proxima();
			assertThat(voltaRev()).isZero();
		}
		assertThat(tentativas()).isEqualTo(1);
	}

	// port: test_ca34_3_regerada_depois_de_antiga_nao_reenvia_a_antiga
	@Test
	void ca11b_11_regerada_junto_com_a_antiga_envia_as_duas_e_depois_nenhuma() {
		falsa.pendentes.add(rev());
		falsa.pendentes.add(rev("2026-09", "2026-10-20T15:00:00Z", "nova", true));
		voltaRev();
		assertThat(textos()).containsExactlyInAnyOrder(TEXTO_REV, "nova");
		proxima();
		falsa.marcadas.clear();
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isEqualTo(2);
	}

	// ------------------------------------------------------------------------------------- janela, intervalo, limite

	static Stream<Arguments> janela() {
		return Stream.of(Arguments.of(7, 59, false), Arguments.of(8, 0, true), Arguments.of(8, 1, true), Arguments.of(12, 0, true),
				Arguments.of(21, 59, true), Arguments.of(22, 0, false), Arguments.of(23, 59, false), Arguments.of(0, 0, false),
				Arguments.of(3, 30, false));
	}

	// port: test_ca34_4_janela_de_horario
	@ParameterizedTest
	@MethodSource("janela")
	void ca11b_11_janela_das_08_as_2159_de_sao_paulo(int hora, int minuto, boolean consulta) {
		em(hora, minuto);
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isEqualTo(consulta ? 1 : 0);
		assertThat(consultasDeRevisao()).isEqualTo(consulta ? 1 : 0);
		assertThat(tentativas()).isEqualTo(consulta ? 1 : 0);
	}

	// port: test_ca34_4_a_janela_e_a_de_sao_paulo_nao_a_do_utc
	@Test
	void ca11b_11_a_janela_e_a_de_sao_paulo_e_nao_a_do_utc() {
		falsa.pendentes.add(rev());
		em(5, 0); // 08:00 UTC
		assertThat(voltaRev()).isZero();
		assertThat(consultasDeRevisao()).isZero();
		em(19, 30); // 22:30 UTC
		assertThat(voltaRev()).isEqualTo(1);
	}

	// port: test_ca34_4_fora_da_janela_nao_gasta_o_intervalo
	@Test
	void ca11b_11_fora_da_janela_nao_gasta_o_intervalo() {
		falsa.pendentes.add(rev());
		em(7, 59);
		assertThat(voltaRev()).isZero();
		em(8, 0);
		assertThat(voltaRev()).isEqualTo(1);
	}

	// port: test_ca34_4_depois_das_22h_a_consulta_da_manha_acontece_de_imediato
	@Test
	void ca11b_11_a_consulta_da_manha_seguinte_acontece_de_imediato() {
		em(21, 59);
		voltaRev();
		relogio.definir(LocalDateTime.of(2026, 10, 13, 8, 0));
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isEqualTo(1);
	}

	// port: test_ca34_4_intervalo_de_10_minutos, test_constantes_da_rotina_das_revisoes (600 s, 3 por volta e janela 8-22 nos testes vizinhos)
	@Test
	void ca11b_11_duas_voltas_em_599_s_consultam_uma_vez_e_em_600_s_duas() {
		voltaRev();
		assertThat(consultasDeRevisao()).isEqualTo(1);
		assertThat(voltaRev()).isZero();
		assertThat(consultasDeRevisao()).isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(599));
		voltaRev();
		assertThat(consultasDeRevisao()).isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(1));
		voltaRev();
		assertThat(consultasDeRevisao()).isEqualTo(2);
		voltaRev();
		assertThat(consultasDeRevisao()).isEqualTo(2);
	}

	// port: test_ca34_4_intervalo_vale_tambem_depois_de_falha_da_central
	@Test
	void ca11b_11_o_intervalo_vale_tambem_depois_de_falha_da_central() {
		falsa.falhasGetRev.add(Resp.json(500, Map.of("erro", "interno")));
		voltaRev();
		relogio.avancar(Duration.ofSeconds(60));
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isZero();
		assertThat(consultasDeRevisao()).isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(540));
		assertThat(voltaRev()).isEqualTo(1);
	}

	// port: test_ca34_4_cada_volta_de_60s_da_rotina_consulta_a_cada_10_minutos
	@Test
	void ca11b_11_cada_volta_de_60_s_da_rotina_consulta_as_revisoes_a_cada_10_minutos() {
		for (int i = 0; i < 20; i++) {
			voltaCompleta();
			relogio.avancar(Duration.ofSeconds(60));
		}
		assertThat(consultasDeRevisao()).isEqualTo(2);
		assertThat(consultasDeLembrete()).isEqualTo(20);
	}

	// port: test_ca34_4_sem_destino_nao_gasta_o_intervalo
	@Test
	void ca11b_11_sem_destino_nao_consulta_nem_gasta_o_intervalo() {
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(dono.id()).update();
		assertThat(voltaRev()).isZero();
		assertThat(consultasDeRevisao()).isZero();
		dono = convDoDono();
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isEqualTo(1);
	}

	// port: test_ca34_4_limite_de_3_por_volta_das_mais_antigas_para_as_mais_novas
	@Test
	void ca11b_11_cinco_revisoes_fora_de_ordem_saem_em_ordem_tres_na_primeira_consulta_e_duas_na_seguinte() {
		var meses = List.of("2026-05", "2026-06", "2026-07", "2026-08", "2026-09");
		for (int i : new int[] { 3, 0, 4, 2, 1 }) {
			falsa.pendentes.add(rev(meses.get(i), "R " + meses.get(i)));
		}
		assertThat(voltaRev()).isEqualTo(3);
		assertThat(textos()).containsExactly("R 2026-05", "R 2026-06", "R 2026-07");
		assertThat(falsa.marcadas).containsExactlyInAnyOrderElementsOf(meses.subList(0, 3));
		proxima();
		assertThat(voltaRev()).isEqualTo(2);
		assertThat(textos().subList(3, 5)).containsExactly("R 2026-08", "R 2026-09");
		proxima();
		assertThat(voltaRev()).isZero();
	}

	// port: test_ca34_4_mesma_competencia_em_duas_geracoes_ordena_pela_geracao
	@Test
	void ca11b_11_mesma_competencia_em_duas_geracoes_ordena_pela_geracao() {
		falsa.pendentes.add(rev("2026-09", "2026-10-20T00:00:00Z", "b", true));
		falsa.pendentes.add(rev("2026-09", "2026-10-01T00:00:00Z", "a", false));
		voltaRev();
		assertThat(textos()).containsExactly("a", "b");
	}

	// D8.6: ordena comparando pontos de codigo, como o sort do Python (U+FFFF vem antes de U+1F600; em UTF-16 seria o contrario)
	@Test
	void ca11b_11_a_ordenacao_compara_pontos_de_codigo_e_nao_unidades_utf16() {
		falsa.pendentes.add(rev("2026-09", "2026-10-01T00:00:00Z😀", "astral", false));
		falsa.pendentes.add(rev("2026-09", "2026-10-01T00:00:00Z￿", "bmp", false));
		voltaRev();
		assertThat(textos()).containsExactly("bmp", "astral");
	}

	// port: test_ca34_4_falha_certa_tambem_gasta_o_limite_da_volta
	@Test
	void ca11b_11_falha_certa_tambem_gasta_o_limite_da_volta() {
		resultadosDeEnvio("400", "400", "400", "400", "400", "400", "400", "400", "400", "400");
		for (int m = 1; m <= 5; m++) {
			falsa.pendentes.add(rev("2026-0" + m, "R" + m));
		}
		voltaRev();
		assertThat(tentativas()).isEqualTo(3);
		assertThat(reservasRev()).isZero();
	}

	// port: test_ca34_4_reservas_que_so_precisam_marcar_nao_gastam_o_limite
	@Test
	void ca11b_11_reservas_que_so_precisam_marcar_nao_gastam_o_limite() {
		for (String m : List.of("2026-06", "2026-07", "2026-08")) {
			semearReservaRev(m, GERADA, em(-60), em(-59), null);
		}
		for (String m : List.of("2026-01", "2026-02", "2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11")) {
			falsa.pendentes.add(rev(m, "R " + m));
		}
		assertThat(voltaRev()).isEqualTo(3);
		assertThat(textos()).containsExactly("R 2026-01", "R 2026-02", "R 2026-09");
		assertThat(falsa.marcadas).contains("2026-06", "2026-07", "2026-08").doesNotContain("2026-10", "2026-11");
		proxima();
		assertThat(voltaRev()).isEqualTo(2);
	}

	// port: test_ca34_4_limite_so_conta_envios_nao_o_que_veio_vazio_ou_invalido
	@Test
	void ca11b_11_o_limite_so_conta_envios_e_nao_o_vazio_ou_invalido() {
		falsa.pendentes.add(rev("2026-01", ""));
		falsa.pendentes.add(rev("2026-13", "x"));
		falsa.pendentes.add(rev("2026-02", "  "));
		falsa.pendentes.add(rev("2026-03", "a"));
		falsa.pendentes.add(rev("2026-04", "b"));
		falsa.pendentes.add(rev("2026-05", "c"));
		assertThat(voltaRev()).isEqualTo(3);
		assertThat(textos()).containsExactly("a", "b", "c");
	}

	// ----------------------------------------------------------------------------------- CA11b.11: central e entradas ruins

	static Stream<Arguments> centralForaDoAr() {
		return Stream.of(
				Arguments.of("timeout", (Supplier<Resp>) Resp::silencio,
						"Revisões da Central: A Central não respondeu em 1 s. Tente de novo daqui a pouco."),
				Arguments.of("queda", (Supplier<Resp>) Resp::fechar,
						"Revisões da Central: Não consegui falar com a Central agora. Tente de novo daqui a pouco."),
				Arguments.of("500", (Supplier<Resp>) () -> Resp.json(500, Map.of("erro", "interno")),
						"Revisões da Central: HTTP 500 (A Central recusou o pedido (HTTP 500).)"),
				Arguments.of("html", (Supplier<Resp>) () -> Resp.bytes(200, "text/html", "<html>x</html>".getBytes()),
						"Revisões da Central: A Central devolveu uma resposta ilegível (HTTP 200)."),
				Arguments.of("dict", (Supplier<Resp>) () -> Resp.json(200, Map.of("itens", List.of(rev()))),
						"Revisões da Central: a resposta não é uma lista"),
				Arguments.of("string", (Supplier<Resp>) () -> Resp.jsonCru(200, "\"texto\"".getBytes()),
						"Revisões da Central: A Central devolveu uma resposta ilegível (HTTP 200)."),
				Arguments.of("null", (Supplier<Resp>) () -> Resp.jsonCru(200, "null".getBytes()),
						"Revisões da Central: A Central devolveu uma resposta ilegível (HTTP 200)."),
				Arguments.of("quebrado", (Supplier<Resp>) () -> Resp.jsonCru(200, "{quebrado".getBytes()),
						"Revisões da Central: A Central devolveu uma resposta ilegível (HTTP 200)."),
				Arguments.of("vazio", (Supplier<Resp>) () -> Resp.jsonCru(200, new byte[0]),
						"Revisões da Central: A Central devolveu uma resposta ilegível (HTTP 200)."),
				Arguments.of("401", (Supplier<Resp>) () -> Resp.json(401, Map.of("erro", "token_invalido")),
						"Revisões da Central: HTTP 401 (A Central recusou o token do assistente (confira CENTRAL_TOKEN). Nada foi gravado.)"),
				Arguments.of("404", (Supplier<Resp>) () -> Resp.json(404, Map.of("erro", "nao_encontrado")),
						"Revisões da Central: HTTP 404 (A Central recusou o pedido (HTTP 404).)"),
				Arguments.of("429", (Supplier<Resp>) () -> Resp.json(429, Map.of("erro", "limite_excedido")),
						"Revisões da Central: HTTP 429 (A Central recusou o pedido (HTTP 429). Muitas chamadas seguidas à Central: "
								+ "tente de novo daqui a pouco.)"),
				Arguments.of("302", (Supplier<Resp>) () -> Resp.vazio(302).com("Location", "/login"),
						"Revisões da Central: A Central respondeu com redirecionamento (HTTP 302); nada foi feito. Confira CENTRAL_URL."));
	}

	// port: test_ca34_5_central_fora_do_ar_nao_derruba_e_o_lembrete_da_volta_sai
	@ParameterizedTest(name = "{0}")
	@MethodSource("centralForaDoAr")
	void ca11b_11_central_fora_do_ar_nao_derruba_e_o_lembrete_da_volta_sai(String rotulo, Supplier<Resp> falha, String aviso) {
		falsa.falhasGetRev.add(falha.get());
		falsa.lembretes.add(item());
		voltaCompleta();
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA (vence hoje, alta)");
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(avisos(aviso)).as(String.join("\n", log.linhas())).isEqualTo(1);
		assertThat(reservasRev()).isZero();
		// a Central volta: a proxima consulta (10 min) envia
		falsa.pendentes.add(rev());
		proxima();
		voltaCompleta();
		assertThat(textos()).contains(TEXTO_REV);
	}

	// port: test_ca34_5_lembrete_com_falha_nao_impede_a_revisao
	@Test
	void ca11b_11_lembrete_com_falha_nao_impede_a_revisao() {
		falsa.falhasGetLembretes.add(Resp.silencio());
		falsa.pendentes.add(rev());
		voltaCompleta();
		assertThat(textos()).containsExactly(TEXTO_REV);
	}

	// port: test_ca34_5_lembrete_e_revisao_na_mesma_volta_saem_normalmente
	@Test
	void ca11b_11_lembrete_e_revisao_na_mesma_volta_saem_na_ordem_lembretes_depois_revisoes() {
		falsa.lembretes.add(item());
		falsa.pendentes.add(rev());
		voltaCompleta();
		assertThat(textos()).containsExactly("Lembrete: Pagar IPVA (vence hoje, alta)", TEXTO_REV);
		assertThat(falsa.ordem).containsExactly("listar_lembretes", "envio:ok", "marcar:7", "listar_rev", "envio:ok", "marcar_rev:2026-09");
	}

	// D8: com parar ligado as revisoes nao comecam
	// port: test_ca34_5_parar_ligado_a_volta_inteira_nao_consulta_as_revisoes
	@Test
	void ca11b_13_parar_ligado_a_volta_inteira_nao_consulta_nada() {
		falsa.pendentes.add(rev());
		falsa.lembretes.add(item());
		var parar = new AtomicBoolean(true);
		rotina.volta(parar);
		assertThat(consultasDeRevisao()).isZero();
		assertThat(tentativas()).isZero();
	}

	// port: test_ca34_5_parar_ligado_nao_comeca_nenhuma_revisao
	@Test
	void ca11b_13_parar_ligado_nao_comeca_nenhuma_revisao() {
		falsa.pendentes.add(rev());
		assertThat(revisoes.verificarUmaVez(new AtomicBoolean(true))).isZero();
		assertThat(tentativas()).isZero();
		assertThat(marcacoesDeRevisao()).isZero();
		assertThat(reservasRev()).isZero();
	}

	// port: test_ca34_5_parar_no_meio_da_volta_termina_a_atual_e_nao_comeca_outra
	@Test
	void ca11b_13_parar_no_meio_da_volta_termina_a_revisao_atual_e_nao_comeca_outra() {
		for (int m = 1; m <= 3; m++) {
			falsa.pendentes.add(rev("2026-0" + m, "R" + m));
		}
		var parar = new AtomicBoolean();
		falsa.aoMarcarRev = () -> parar.set(true);
		assertThat(revisoes.verificarUmaVez(parar)).isEqualTo(1);
		assertThat(textos()).containsExactly("R1");
	}

	static Stream<Object> corposQueNaoSaoLista() {
		return Stream.of("[]", "{}", "{\"itens\":[]}", "\"x\"", "5", "null", "[null,1,\"x\",[],{},{\"competencia\":5}]");
	}

	// port: test_ca34_5_lista_vazia_ou_que_nao_e_lista_nao_envia
	@ParameterizedTest
	@MethodSource("corposQueNaoSaoLista")
	void ca11b_11_lista_vazia_ou_que_nao_e_lista_nao_envia(String corpo) {
		falsa.corpoRev = JSON.readTree(corpo);
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(marcacoesDeRevisao()).isZero();
		assertThat(reservasRev()).isZero();
	}

	@Test
	void ca11b_11_corpo_que_nao_e_lista_da_o_warning_da_resposta() {
		falsa.corpoRev = Map.of("itens", List.of(rev()));
		assertThat(voltaRev()).isZero();
		assertThat(avisos("Revisões da Central: a resposta não é uma lista")).isEqualTo(1);
	}

	static Stream<Arguments> textosInvalidos() {
		return Stream.of(Arguments.of(""), Arguments.of("   "), Arguments.of("\n\t  "), Arguments.of((Object) null), Arguments.of(5),
				Arguments.of(List.of()), Arguments.of(Map.of("a", 1)), Arguments.of(true));
	}

	// port: test_ca34_5_texto_vazio_ou_invalido_nao_envia_nem_marca
	@ParameterizedTest
	@MethodSource("textosInvalidos")
	void ca11b_11_texto_vazio_ou_invalido_nao_envia_nem_marca_e_avisa_uma_vez_por_hora(Object texto) {
		falsa.pendentes.add(rev("2026-09", texto));
		falsa.pendentes.add(rev("2026-10", "ok"));
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(textos()).containsExactly("ok");
		assertThat(falsa.marcadas).containsExactly("2026-10");
		assertThat(reservaRev()).isNull();
		assertThat(avisos(SEM_TEXTO)).isEqualTo(1);
		proxima();
		voltaRev();
		assertThat(avisos(SEM_TEXTO)).as("uma vez por hora").isEqualTo(1);
	}

	// port: test_ca34_5_texto_vazio_sem_tentar_marcar_continua_pendente_na_central
	@Test
	void ca11b_11_texto_vazio_continua_pendente_na_central() {
		falsa.pendentes.add(rev("2026-09", ""));
		voltaRev();
		proxima();
		voltaRev();
		assertThat(marcacoesDeRevisao()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(consultasDeRevisao()).isEqualTo(2);
	}

	static Stream<Object> competenciasInvalidas() {
		return Stream.of("2026-13", "2026-00", "2026-9", "26-09", "2026-09-01", "../etc", "..", "2026-09/../x", "2026/09",
				"2026-09/enviada", "2026-09\n", " 2026-09", "2026-09 ", "２０２６-09", "2026-09?x=1", "2026-09#", "%2e%2e", "", 202609,
				List.of("2026-09"), "setembro", "2026-09\u0000", "٢٠٢٦-٠٩");
	}

	// port: test_ca34_5_competencia_invalida_e_pulada_e_nunca_vai_ao_caminho
	@ParameterizedTest
	@MethodSource("competenciasInvalidas")
	void ca11b_11_competencia_invalida_e_pulada_e_nunca_vai_ao_caminho(Object competencia) {
		var ruim = new LinkedHashMap<String, Object>();
		ruim.put("competencia", competencia);
		ruim.put("geradaEm", GERADA);
		ruim.put("texto", "x");
		ruim.put("atualizada", false);
		falsa.pendentes.add(ruim);
		falsa.pendentes.add(rev("2026-10", "valida"));
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(textos()).containsExactly("valida");
		assertThat(central.pedidos().stream().map(p -> p.caminho()).toList())
			.containsExactly(PREFIXO + "/revisoes/pendentes", PREFIXO + "/revisoes/2026-10/enviada");
		assertThat(jdbc.sql("SELECT competencia FROM central_revisao").query(String.class).list()).containsExactly("2026-10");
		assertThat(avisos(ITEM_REV_IGNORADO)).isEqualTo(1);
	}

	static Stream<Object> geradasInvalidas() {
		return Stream.of("", "   ", 5, List.of(), Map.of("a", 1), true);
	}

	// port: test_ca34_5_sem_gerada_em_valido_e_pulada
	@ParameterizedTest
	@MethodSource("geradasInvalidas")
	void ca11b_11_sem_gerada_em_valido_e_pulada(Object gerada) {
		var ruim = new LinkedHashMap<String, Object>();
		ruim.put("competencia", "2026-09");
		ruim.put("geradaEm", gerada);
		ruim.put("texto", "x");
		falsa.pendentes.add(ruim);
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isZero();
		assertThat(marcacoesDeRevisao()).isZero();
		assertThat(avisos(ITEM_REV_IGNORADO)).isEqualTo(1);
	}

	@Test
	void ca11b_11_item_sem_gerada_em_nenhum_e_pulado_e_o_gerada_em_e_aparado() {
		var semGerada = new LinkedHashMap<String, Object>();
		semGerada.put("competencia", "2026-08");
		semGerada.put("texto", "x");
		falsa.pendentes.add(semGerada);
		falsa.pendentes.add(rev("2026-09", " " + GERADA + " ", "ok", false));
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(reservaRev("2026-09", GERADA)).isNotNull();
		assertThat(reservasRev()).isEqualTo(1);
	}

	// port: test_ca34_5_resposta_com_token_ecoado_nao_vai_ao_log
	@Test
	void ca11b_11_resposta_com_token_ecoado_nao_vai_ao_log() {
		falsa.falhasGetRev.add(Resp.json(500, Map.of("erro", "interno", "mensagem", "falhou com Bearer " + TOKEN)));
		voltaRev();
		assertThat(avisos("Revisões da Central: HTTP 500 (")).isEqualTo(1);
		assertThat(log.tudo()).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 10));
		assertThat(logCompleto.tudo()).doesNotContain(TOKEN);
	}

	// port: test_ca34_5_excecao_inesperada_numa_revisao_nao_segura_as_outras
	@Test
	void ca11b_11_excecao_numa_revisao_nao_segura_as_outras_e_o_warning_nao_leva_o_token() {
		jdbc.sql("CREATE TRIGGER trava_rev_08 BEFORE INSERT ON central_revisao WHEN NEW.competencia = '2026-08' "
				+ "BEGIN SELECT RAISE(ABORT, 'bug " + TOKEN + "'); END").update();
		try {
			falsa.pendentes.add(rev("2026-08", "a"));
			falsa.pendentes.add(rev("2026-09", "b"));
			assertThat(voltaRev()).isEqualTo(1);
		}
		finally {
			jdbc.sql("DROP TRIGGER IF EXISTS trava_rev_08").update();
		}
		assertThat(textos()).containsExactly("b");
		assertThat(log.linhas().stream().filter(l -> l.startsWith("WARNING Revisão 2026-08: falha (")).count()).isEqualTo(1);
		assertThat(log.tudo()).doesNotContain(TOKEN);
		assertThat(falsa.marcadas).containsExactly("2026-09");
		proxima();
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(textos()).containsExactly("b", "a");
	}

	// port: test_ca34_5_item_com_texto_com_token_do_ecoado_nao_e_problema_do_cliente
	// o texto vem da Central e vai ao dono como veio (D11); nada do token sobra no banco
	@Test
	void ca11b_11_nada_do_token_sobra_nas_colunas_da_reserva() {
		falsa.pendentes.add(rev("2026-09", "Revisão pronta"));
		voltaRev();
		var linhas = jdbc.sql("SELECT * FROM central_revisao").query().listOfRows();
		assertThat(linhas.toString()).doesNotContain(TOKEN);
	}

	// port: test_isolamento_a_reserva_nao_depende_da_conversa_e_nao_toca_outras_tabelas
	@Test
	void ca11b_11_a_rotina_so_toca_central_revisao_e_mensagem_enviada_da_conversa_do_dono() {
		var outra = conv(OUTRO);
		var antes = new LinkedHashMap<String, Integer>();
		for (String t : List.of("mensagem", "fato", "uso", "central_lembrete")) {
			antes.put(t, contar(t, ""));
		}
		falsa.pendentes.add(rev());
		voltaRev();
		for (var e : antes.entrySet()) {
			assertThat(contar(e.getKey(), "")).as(e.getKey()).isEqualTo(e.getValue());
		}
		assertThat(contar("mensagem_enviada", "conversa_id = ?", outra.id())).isZero();
	}

	// port: test_reserva_sobrevive_a_conversa_apagada_e_nao_reenvia
	@Test
	void ca11b_11_a_reserva_da_revisao_sobrevive_a_conversa_apagada_e_nao_reenvia() {
		falsa.pendentes.add(rev());
		falsa.falhasMarcarRev.add(Resp.json(500, Map.of("erro", "interno")));
		voltaRev();
		jdbc.sql("DELETE FROM mensagem_enviada WHERE conversa_id = ?").param(dono.id()).update();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(dono.id()).update();
		dono = convDoDono();
		proxima();
		assertThat(voltaRev()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcadas).containsExactly("2026-09");
	}
}
