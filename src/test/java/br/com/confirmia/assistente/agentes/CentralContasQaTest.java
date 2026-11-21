package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.10 (ataques à spec 46): porte de {@code test_qa_spec46.py} (43 funções). Valor, conta, escopo, datas, dia,
 * erros, idempotência, segredo e a garantia 4, tudo contra a {@code CentralFalsa}, sem rede e sem WhatsApp real. As funções
 * {@code test_garantia4_sem_configuracao_recusa_sem_rede} e {@code test_garantia4_numero_do_dono_invalido_bloqueia} (que precisam
 * de contexto próprio) estão em CentralSemUrlTest, CentralSemTokenTest e CentralNumeroInvalidoTest, que agora iteram as 37.
 */
@Timeout(300)
class CentralContasQaTest extends BaseDaCentral11c {

	static final BigInteger DEZ_A_30 = BigInteger.TEN.pow(30);

	static Stream<Object> valoresInvalidos() {
		return Stream.of(null, "", "   ", 0, 0.0, "0", "0,00", -1, "-280", -0.0, true, false, "1e3", "1E+3", "2.5e2", "abc", "NaN",
				"Infinity", Double.NaN, Double.POSITIVE_INFINITY, List.of(280), Map.of("v", 1), "1,234", "1,234,567", "٣٠٠");
	}

	// port: test_qa_spec46.py::test_ca46_2_valor_invalido_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("valoresInvalidos")
	void ca11c_10_valor_invalido_nao_chama_a_central(Object valor) {
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", valor);
		assertThat(ehErroCentral(e)).isTrue();
		semPedidos();
	}

	static Stream<Arguments> valoresAceitos() {
		return Stream.of(Arguments.of("2.300", "2300"), Arguments.of("1.234,56", "1234.56"), Arguments.of("2300,00", "2300"),
				Arguments.of("R$2.300", "2300"), Arguments.of(1_000_000_000_000L, "1000000000000"),
				Arguments.of(1e22, "10000000000000000000000"), Arguments.of("  280  ", "280"), Arguments.of(0.1 + 0.2, "0.3"));
	}

	// port: test_qa_spec46.py::test_ca46_2_valor_aceito_normalizado
	@ParameterizedTest
	@MethodSource("valoresAceitos")
	void ca11c_10_valor_aceito_normalizado(Object valor, String esperado) throws Exception {
		rodar("central_conta_ajustar", "conta", "luz", "valor", valor);
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo(esperado);
	}

	// port: test_qa_spec46.py::test_ca46_2_zero_ponto_tres_casas_e_decimal_nao_milhar
	@ParameterizedTest
	@ValueSource(strings = { "0.300:0.3", "0.500:0.5", "0.250:0.25" })
	void ca11c_10_zero_ponto_tres_casas_e_decimal_nao_milhar(String par) throws Exception {
		rodar("central_conta_ajustar", "conta", "luz", "valor", par.split(":")[0]);
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo(par.split(":")[1]);
	}

	// port: test_qa_spec46.py::test_ca46_2_pontos_de_milhar_malformados_nao_viram_numero_silencioso
	@Test
	void ca11c_10_pontos_de_milhar_malformados_nao_viram_numero_silencioso() {
		recusaLocal("central_conta_ajustar", entrada("conta", "luz", "valor", "12.34.56"));
	}

	static Stream<Object> contasInvalidas() {
		return Stream.of(null, "", "   ", "\n", 5, true, List.of("luz"), Map.of("n", "luz"), "luz\naluguel", "luz\r\nx", "luz\u2028x",
				"x".repeat(101), "ç".repeat(101), "😀".repeat(101), "😀".repeat(100));
	}

	// port: test_qa_spec46.py::test_ca46_3_conta_invalida_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("contasInvalidas")
	void ca11c_10_conta_invalida_nao_chama_a_central(Object conta) {
		recusaLocal("central_conta_ajustar", entrada("conta", conta, "valor", "280"));
		recusaLocal("central_conta_encerrar", entrada("conta", conta, "aPartirDe", "2026-12"));
	}

	static Stream<Object> contasUnicode() {
		return Stream.of("Água & Luz", "Cartão 💳", "日本語の家賃", "x".repeat(100), "  Luz  ", "😀".repeat(50));
	}

	// port: test_qa_spec46.py::test_ca46_3_conta_unicode_e_limite_100_chegam_em_utf8
	@ParameterizedTest
	@MethodSource("contasUnicode")
	void ca11c_10_conta_unicode_e_limite_100_chegam_em_utf8(String conta) throws Exception {
		rodar("central_conta_ajustar", "conta", conta, "valor", "280");
		assertThat(corpo(unicoPedido()).get("conta").asString()).isEqualTo(conta.strip());
	}

	// port: test_qa_spec46.py::test_ca46_3_sem_conta_nenhuma_chave_gasta
	@Test
	void ca11c_10_sem_conta_nenhuma_chave_gasta() throws Exception {
		recusa("central_conta_ajustar", "valor", "280");
		responderSempre(Resp.json(200, mapa("descricao", "Luz ajustada", "chave", "MQA46:1")));
		String m = mid("MQA46");
		central.regra(p -> Resp.json(200, mapa("descricao", "Luz ajustada", "chave", p.chave())));
		rodarComId(m, "central_conta_ajustar", "conta", "luz", "valor", "280");
		assertThat(central.chaves()).containsExactly(m + ":1");
	}

	static Stream<Arguments> escoposNormalizados() {
		return Stream.of(Arguments.of("mes", "MES"), Arguments.of("Mes", "MES"), Arguments.of(" MES ", "MES"),
				Arguments.of("daqui_em_diante", "DAQUI_EM_DIANTE"));
	}

	// port: test_qa_spec46.py::test_ca46_3_escopo_em_minusculas_normaliza
	@ParameterizedTest
	@MethodSource("escoposNormalizados")
	void ca11c_10_escopo_em_minusculas_normaliza(String escopo, String esperado) throws Exception {
		rodar("central_conta_ajustar", "conta", "luz", "valor", "280", "escopo", escopo);
		assertThat(corpo(unicoPedido()).get("escopo").asString()).isEqualTo(esperado);
	}

	static Stream<Object> escoposInvalidos() {
		return Stream.of("MÊS", "daqui em diante", "TODOS", 1, true, List.of("MES"), "MES,DAQUI_EM_DIANTE");
	}

	// port: test_qa_spec46.py::test_ca46_3_escopo_invalido
	@ParameterizedTest
	@MethodSource("escoposInvalidos")
	void ca11c_10_escopo_invalido(Object escopo) {
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", "280", "escopo", escopo);
		assertThat(e.getMessage()).contains("Escopo inválido");
		semPedidos();
	}

	static Stream<Object> mesesInvalidos() {
		return Stream.of("2026-13", "2026-1", "2026-00", "2026-12-01", "26-12", "2026/12", "dez/2026", 202612, true, "2026-１２",
				"٢٠٢٦-١٢", "2026-12\n2026-12", "20261-2");
	}

	// port: test_qa_spec46.py::test_ca46_3_apartirde_invalido
	@ParameterizedTest
	@MethodSource("mesesInvalidos")
	void ca11c_10_apartirde_invalido(Object mes) {
		recusaLocal("central_conta_ajustar", entrada("conta", "luz", "valor", "280", "aPartirDe", mes));
		recusaLocal("central_conta_encerrar", entrada("conta", "luz", "aPartirDe", mes));
	}

	static Stream<Object> diasInvalidos() {
		return Stream.of(0, 32, -1, 100, "0", "32", "-3", 10.5, "10.0", "dez", true, false, List.of(10), Double.NaN,
				Double.POSITIVE_INFINITY, "１０", DEZ_A_30);
	}

	// port: test_qa_spec46.py::test_ca46_3_dia_vencimento_invalido
	@ParameterizedTest
	@MethodSource("diasInvalidos")
	void ca11c_10_dia_vencimento_invalido(Object dia) {
		recusaLocal("central_conta_ajustar", entrada("conta", "cartão", "diaVencimento", dia));
	}

	static Stream<Arguments> diasValidos() {
		return Stream.of(Arguments.of(1, 1), Arguments.of(31, 31), Arguments.of("10", 10), Arguments.of(10.0, 10), Arguments.of(" 7 ", 7));
	}

	// port: test_qa_spec46.py::test_ca46_3_dia_vencimento_valido
	@ParameterizedTest
	@MethodSource("diasValidos")
	void ca11c_10_dia_vencimento_valido(Object dia, int esperado) throws Exception {
		rodar("central_conta_ajustar", "conta", "cartão", "diaVencimento", dia);
		var p = unicoPedido();
		assertThat(p.texto()).isEqualTo(j("{'conta':'cartão','diaVencimento':" + esperado + ",'aPartirDe':'2026-10','escopo':'DAQUI_EM_DIANTE'}"));
		assertThat(corpo(p).get("diaVencimento").isInt()).isTrue();
	}

	// port: test_qa_spec46.py::test_ca46_3_dia_zero_com_valor_nao_e_ignorado
	@Test
	void ca11c_10_dia_zero_com_valor_nao_e_ignorado() {
		recusaLocal("central_conta_ajustar", "Dia de vencimento", entrada("conta", "luz", "valor", "280", "diaVencimento", 0));
	}

	// port: test_qa_spec46.py::test_ca46_3_valor_e_dia_juntos_com_mes_recusa
	@Test
	void ca11c_10_valor_e_dia_juntos_com_mes_recusa() {
		recusaLocal("central_conta_ajustar", "vencimento", entrada("conta", "luz", "valor", "280", "diaVencimento", 10, "escopo", "mes"));
	}

	// port: test_qa_spec46.py::test_ca46_3_campos_desconhecidos_recusados
	@Test
	void ca11c_10_campos_desconhecidos_recusados() {
		recusaLocal("central_conta_ajustar", entrada("conta", "luz", "valor", "1", "dryRun", true));
		recusaLocal("central_conta_ajustar", entrada("conta", "luz", "valor", "1", "Valor", "2"));
		recusaLocal("central_conta_encerrar", entrada("conta", "luz", "aPartirDe", "2026-12", "escopo", "MES"));
	}

	static Stream<Object> competenciasMalformadas() {
		return Stream.of("2026-13", "2026-1", "2026-12\nx", 2026, true, List.of("2026-11"), "2026-11-01");
	}

	// port: test_qa_spec46.py::test_ca46_1_competencia_malformada_nao_chama
	@ParameterizedTest
	@MethodSource("competenciasMalformadas")
	void ca11c_10_competencia_malformada_nao_chama(Object valor) {
		recusaLocal("central_contas", entrada("competencia", valor));
	}

	// port: test_qa_spec46.py::test_ca46_1_consulta_nao_gasta_chave_nem_manda_idempotency
	@Test
	void ca11c_10_consulta_nao_gasta_chave_nem_manda_idempotency() throws Exception {
		central.regra(p -> p.metodo().equals("GET") ? Resp.json(200, mapa("texto", "ok", "contas", List.of()))
				: Resp.json(200, mapa("descricao", "d", "chave", p.chave())));
		String m = mid("MCONS");
		rodarComId(m, "central_contas");
		assertThat(pedido(0).header("idempotency-key")).isNull();
		// a proxima escrita do turno seria a primeira: a leitura nao gastou numero
		var saidas = emTurno(m, () -> exec("central_contas"), () -> exec("central_conta_ajustar", entrada("conta", "luz", "valor", "1")));
		assertThat(saidas).hasSize(2);
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1");
	}

	static Stream<Resp> respostasEstranhas() {
		return Stream.of(Resp.texto(200, "<html>"), Resp.json(200, "[1,2]"), Resp.json(200, "{}"),
				Resp.json(200, mapa("texto", null, "contas", "x")));
	}

	// port: test_qa_spec46.py::test_ca46_1_resposta_estranha_nao_levanta_excecao_inesperada
	@ParameterizedTest
	@MethodSource("respostasEstranhas")
	void ca11c_10_resposta_estranha_nao_levanta_excecao_inesperada(Resp resposta) {
		responderSempre(resposta);
		try {
			String r = rodar("central_contas");
			assertThat(r).isNotNull();
		}
		catch (Exception e) {
			assertThat(ehErroCentral(e)).as("so ErroCentral: " + e).isTrue();
		}
	}

	static Stream<Object> corposDeErro() {
		return Stream.of(mapa(), mapa("erro", "valor_invalido"), mapa("erro", "regra_negocio", "codigo", "RN-117"),
				mapa("mensagem", null), mapa("mensagem", 5), mapa("erro", "conta_desconhecida"),
				mapa("erro", "conta_desconhecida", "sugestoes", "Luz"),
				mapa("erro", "conta_desconhecida", "sugestoes", java.util.Arrays.asList(null, 3, " ")));
	}

	// port: test_qa_spec46.py::test_ca46_5_422_sem_mensagem_ainda_explica
	@ParameterizedTest
	@MethodSource("corposDeErro")
	void ca11c_10_422_sem_mensagem_ainda_explica(Object corpoDeErro) {
		responderJson(422, corpoDeErro);
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", "280");
		assertThat(e.getMessage()).contains("HTTP 422");
	}

	// port: test_qa_spec46.py::test_ca46_5_422_nao_trava_a_chave_e_retentativa_com_corpo_novo_usa_nova
	@Test
	void ca11c_10_422_nao_trava_a_chave() {
		responderJson(422, mapa("erro", "ajuste_vazio", "mensagem", "x"));
		String m = mid("MQ422");
		var saidas = emTurno(m, () -> exec("central_conta_ajustar", entrada("conta", "luz", "valor", "1")));
		assertThat(saidas.getFirst()).isInstanceOf(Exception.class);
		assertThat(central.chaves()).containsExactly(m + ":1");
	}

	static Stream<Arguments> cincoXx() {
		var l = new ArrayList<Arguments>();
		for (int status : List.of(500, 502, 503, 504)) {
			l.add(Arguments.of(status, "central_conta_ajustar", entrada("conta", "luz", "valor", "1")));
			l.add(Arguments.of(status, "central_conta_encerrar", entrada("conta", "luz", "aPartirDe", "2026-12")));
		}
		return l.stream();
	}

	// port: test_qa_spec46.py::test_ca46_5_5xx_incerto_mesmo_sem_corpo
	@ParameterizedTest
	@MethodSource("cincoXx")
	void ca11c_10_5xx_incerto_mesmo_sem_corpo(int status, String nome, Map<String, Object> args) {
		responderSempre(Resp.vazio(status));
		var e = recusa(nome, args);
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).contains("não repita sem conferir");
	}

	// port: test_qa_spec46.py::test_ca46_5_qualquer_timeout_vira_erro_incerto (connect, read, pool e write: no HTTP real, todos viram o prazo estourado)
	@Test
	void ca11c_10_qualquer_timeout_vira_erro_incerto() {
		responderSempre(Resp.silencio());
		var e = recusa("central_conta_encerrar", "conta", "luz", "aPartirDe", "2026-12");
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).isTrue();
	}

	static Stream<Resp> falhasDeTransporte() {
		return Stream.of(Resp.fechar(), Resp.lixo(), Resp.corpoCortado(), Resp.fechar());
	}

	// port: test_qa_spec46.py::test_ca46_5_excecao_de_transporte_nao_escapa_como_estranha (RuntimeError, OSError, RemoteProtocolError e ConnectError viram queda de conexao real)
	@ParameterizedTest
	@MethodSource("falhasDeTransporte")
	void ca11c_10_excecao_de_transporte_nao_escapa_como_estranha(Resp resposta) {
		responderSempre(resposta);
		assertThat(ehErroCentral(recusa("central_conta_ajustar", "conta", "luz", "valor", "1"))).isTrue();
		assertThat(ehErroCentral(recusa("central_contas"))).isTrue();
	}

	// port: test_qa_spec46.py::test_ca46_5_429_manda_tentar_depois
	@Test
	void ca11c_10_429_manda_tentar_depois() {
		responderJson(429, mapa("erro", "limite_excedido", "mensagem", "Calma."));
		assertThat(recusa("central_conta_ajustar", "conta", "luz", "valor", "1").getMessage()).contains("daqui a pouco");
	}

	// port: test_qa_spec46.py::test_ca46_5_429_depois_retentativa_identica_reusa_chave
	@Test
	void ca11c_10_429_depois_retentativa_identica_reusa_chave() {
		var n = new java.util.concurrent.atomic.AtomicInteger();
		central.regra(p -> n.incrementAndGet() == 1 ? Resp.json(429, mapa("erro", "limite_excedido", "mensagem", "Calma."))
				: escrita(p, "Luz ajustada"));
		String m = mid("M429");
		var c = chamada("central_conta_encerrar", entrada("conta", "academia", "aPartirDe", "2026-12"));
		var res = rodarPelaConversa(DONO, m, c, c);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
		assertThat(ehErro(res.get(0))).isTrue();
		assertThat(ehErro(res.get(1))).isFalse();
	}

	// port: test_qa_spec46.py::test_ca46_5_401_nao_vaza_token_e_diz_nada_gravado
	@Test
	void ca11c_10_401_nao_vaza_token_e_diz_nada_gravado() {
		responderJson(401, mapa("erro", "token_invalido", "mensagem", TOKEN));
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", "1");
		assertThat(e.getMessage()).doesNotContain(TOKEN).contains("Nada foi gravado");
	}

	// port: test_qa_spec46.py::test_ca46_5_redirecionamento_nao_e_seguido
	@Test
	void ca11c_10_redirecionamento_nao_e_seguido() {
		responderSempre(Resp.vazio(302).com("Location", "http://servico.exemplo.test/"));
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", "1");
		assertThat(e.getMessage()).contains("redirecionamento");
		assertThat(central.pedidos()).hasSize(1);
	}

	// --- CA46.6: idempotência ---

	// port: test_qa_spec46.py::test_ca46_6_timeout_e_retentativa_identica_mesma_chave_encerrar
	@Test
	void ca11c_10_timeout_e_retentativa_identica_mesma_chave_encerrar() {
		timeoutNaPrimeira("Luz ajustada");
		String m = mid("MTE");
		var c = chamada("central_conta_encerrar", entrada("conta", "academia", "aPartirDe", "2026-12"));
		rodarPelaConversa(DONO, m, c, c);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_qa_spec46.py::test_ca46_6_retentativa_com_valor_equivalente_mesma_chave
	@Test
	void ca11c_10_retentativa_com_valor_equivalente_mesma_chave() {
		timeoutNaPrimeira("Luz ajustada");
		String m = mid("MEQ");
		rodarPelaConversa(DONO, m, chamada("central_conta_ajustar", entrada("conta", "luz", "valor", "280,50")),
				chamada("central_conta_ajustar", entrada("conta", " luz ", "valor", 280.5)));
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_qa_spec46.py::test_ca46_6_pedido_diferente_apos_timeout_usa_chave_nova
	@Test
	void ca11c_10_pedido_diferente_apos_timeout_usa_chave_nova() {
		timeoutNaPrimeira("Luz ajustada");
		String m = mid("MDIF");
		rodarPelaConversa(DONO, m, chamada("central_conta_ajustar", entrada("conta", "luz", "valor", "280")),
				chamada("central_conta_ajustar", entrada("conta", "luz", "valor", "290")));
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2");
	}

	// port: test_qa_spec46.py::test_ca46_6_ajustar_e_encerrar_mesma_conta_nao_compartilham_chave
	@Test
	void ca11c_10_ajustar_e_encerrar_mesma_conta_nao_compartilham_chave() {
		responderEscrita("Luz ajustada");
		String m = mid("MDOIS");
		rodarPelaConversa(DONO, m, chamada("central_conta_ajustar", entrada("conta", "luz", "valor", "280")),
				chamada("central_conta_encerrar", entrada("conta", "luz", "aPartirDe", "2026-12")));
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2");
	}

	// port: test_qa_spec46.py::test_ca46_6_reentrega_do_webhook_repete_as_chaves
	@Test
	void ca11c_10_reentrega_do_webhook_repete_as_chaves() {
		responderEscrita("Luz ajustada");
		String m = mid("MRE");
		for (int i = 0; i < 2; i++) {
			emTurno(m, () -> exec("central_conta_ajustar", entrada("conta", "luz", "valor", "280")));
		}
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	static Stream<Object> originaisMalformados() {
		return Stream.of(null, "x", List.of(), mapa("descricao", null), mapa("descricao", 3, "chave", 9));
	}

	// port: test_qa_spec46.py::test_ca46_6_409_com_original_malformado_nao_quebra
	@ParameterizedTest
	@MethodSource("originaisMalformados")
	void ca11c_10_409_com_original_malformado_nao_quebra(Object original) throws Exception {
		responderJson(409, mapa("erro", "chave_reutilizada", "original", original));
		String r = rodar("central_conta_ajustar", "conta", "luz", "valor", "1");
		assertThat(r).contains("Já estava feito").contains("Não repita").contains("a operação original desta mensagem");
	}

	// port: test_qa_spec46.py::test_ca46_6_409_de_outro_erro_e_erro
	@Test
	void ca11c_10_409_de_outro_erro_e_erro() {
		responderJson(409, mapa("erro", "conflito", "mensagem", "Em uso."));
		assertThat(recusa("central_conta_encerrar", "conta", "luz", "aPartirDe", "2026-12").getMessage()).contains("Em uso");
	}

	// port: test_qa_spec46.py::test_ca46_6_replay_case_insensitive
	@ParameterizedTest
	@ValueSource(strings = { "true", "TRUE", "True" })
	void ca11c_10_replay_case_insensitive(String cabecalho) throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "d", "chave", "K")).com("Idempotent-Replay", cabecalho));
		assertThat(rodar("central_conta_ajustar", "conta", "luz", "valor", "1")).startsWith("Já estava feito");
	}

	// port: test_qa_spec46.py::test_ca46_6_replay_false_e_feito_normal
	@Test
	void ca11c_10_replay_false_e_feito_normal() throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "d", "chave", "K")).com("Idempotent-Replay", "false"));
		assertThat(rodar("central_conta_ajustar", "conta", "luz", "valor", "1")).startsWith("Feito na Central");
	}

	// port: test_qa_spec46.py::test_ca46_6_concorrencia_duas_conversas_nao_misturam_chaves (threads reais, com latch)
	@Test
	void ca11c_10_concorrencia_duas_conversas_nao_misturam_chaves() throws Exception {
		responderEscrita("Luz ajustada");
		convDoDono();
		var rs = paralelo(turnoEm("MA", "central_conta_ajustar", entrada("conta", "luz", "valor", "1")),
				turnoEm("MB", "central_conta_ajustar", entrada("conta", "luz", "valor", "2")));
		assertThat((String) rs.get(0)).contains("MA:1");
		assertThat((String) rs.get(1)).contains("MB:1");
		assertThat(central.chaves().stream().sorted().toList()).containsExactly("MA:1", "MB:1");
	}

	// --- Segredo ---

	static Stream<Arguments> tokenEModos() {
		var l = new ArrayList<Arguments>();
		for (String nome : List.of("central_conta_ajustar", "central_conta_encerrar", "central_contas")) {
			for (String modo : List.of("descricao", "mensagem", "sugestao", "chave", "texto", "url_encoded")) {
				l.add(Arguments.of(nome, modo));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec46.py::test_token_nunca_aparece_no_texto_devolvido
	@ParameterizedTest
	@MethodSource("tokenEModos")
	void ca11c_19_token_nunca_aparece_no_texto_devolvido(String nome, String modo) {
		String t = modo.equals("url_encoded") ? URLEncoder.encode(TOKEN, StandardCharsets.UTF_8) : TOKEN;
		central.regra(p -> switch (modo) {
			case "mensagem" -> Resp.json(422, mapa("erro", "valor_invalido", "mensagem", "erro " + t));
			case "sugestao" -> Resp.json(422, mapa("erro", "conta_desconhecida", "mensagem", "m", "sugestoes", List.of(t)));
			case "chave" -> Resp.json(200, mapa("descricao", "d", "chave", t + ":1", "texto", "t"));
			case "texto" -> Resp.json(200, mapa("texto", "Bearer " + t, "descricao", "d"));
			default -> Resp.json(200, mapa("descricao", "Luz " + t, "texto", "x " + t, "contas", List.of(mapa("n", t))));
		});
		var args = switch (nome) {
			case "central_conta_ajustar" -> entrada("conta", "luz", "valor", "1");
			case "central_conta_encerrar" -> entrada("conta", "luz", "aPartirDe", "2026-12");
			default -> entrada();
		};
		String saida;
		try {
			saida = rodar(nome, args);
		}
		catch (Exception e) {
			assertThat(ehErroCentral(e)).isTrue();
			saida = e.getMessage();
		}
		assertThat(saida).doesNotContain(TOKEN);
	}

	// port: test_qa_spec46.py::test_token_nao_vai_ao_log_nem_com_erro_de_transporte
	@Test
	void ca11c_19_token_nao_vai_ao_log_nem_com_erro_de_transporte() {
		responderSempre(Resp.lixo());
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", "1");
		assertThat(log.tudo()).doesNotContain(TOKEN);
		assertThat(logCompleto.tudo()).doesNotContain(TOKEN);
		assertThat(e.getMessage()).doesNotContain(TOKEN);
	}

	// --- Garantia 4 ---

	static Stream<Arguments> jidsENomes() {
		var l = new ArrayList<Arguments>();
		for (String jid : List.of(OUTRO, GRUPO_CENTRAL, "", "x")) {
			for (String nome : List.of("central_conta_ajustar", "central_conta_encerrar", "central_contas")) {
				l.add(Arguments.of(jid, nome));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec46.py::test_garantia4_conferir_vem_antes_da_validacao_e_nao_chama
	@ParameterizedTest
	@MethodSource("jidsENomes")
	void ca11c_4_conferir_vem_antes_da_validacao_e_nao_chama(String jid, String nome) {
		var args = switch (nome) {
			case "central_conta_ajustar" -> entrada("conta", "luz", "valor", "1");
			case "central_conta_encerrar" -> entrada("conta", "luz", "aPartirDe", "2026-12");
			default -> entrada("competencia", "2026-13");
		};
		assertThat(recusaEm(jid, nome, args).getMessage()).contains("conversa do dono");
		if (!nome.equals("central_contas")) {
			assertThat(recusaEm(jid, nome, entrada("conta", "", "lixo", 1)).getMessage()).contains("conversa do dono");
		}
		semPedidos();
	}

	// --- Esquema oferecido ao modelo ---

	// port: test_qa_spec46.py::test_esquema_ajustar_e_encerrar_batem_com_o_executor
	@Test
	void ca11c_10_esquema_ajustar_e_encerrar_batem_com_o_executor() {
		JsonNode aj = ferramenta("central_conta_ajustar").get("input_schema");
		JsonNode en = ferramenta("central_conta_encerrar").get("input_schema");
		JsonNode co = ferramenta("central_contas").get("input_schema");
		assertThat(nomes(aj.get("properties"))).isEqualTo(Set.of("conta", "valor", "diaVencimento", "aPartirDe", "escopo"));
		assertThat(aj.get("required").toString()).isEqualTo("[\"conta\"]");
		assertThat(aj.get("properties").get("escopo").get("enum").toString()).isEqualTo("[\"MES\",\"DAQUI_EM_DIANTE\"]");
		assertThat(aj.get("properties").get("diaVencimento").get("minimum").asInt()).isEqualTo(1);
		assertThat(aj.get("properties").get("diaVencimento").get("maximum").asInt()).isEqualTo(31);
		assertThat(nomes(en.get("properties"))).isEqualTo(Set.of("conta", "aPartirDe"));
		assertThat(en.get("required").toString()).isEqualTo("[\"conta\",\"aPartirDe\"]");
		assertThat(nomes(co.get("properties"))).isEqualTo(Set.of("competencia"));
	}

	static Set<String> nomes(JsonNode objeto) {
		var s = new java.util.HashSet<String>();
		objeto.propertyNames().forEach(s::add);
		return s;
	}
}
