package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.12 a CA11c.14, CA11c.17 a CA11c.19 (ataques às oito ferramentas de investimento): porte de
 * {@code test_qa_spec48.py} (97 funções). O relógio é sempre com fuso (2026-10-12T15:00:00Z). As funções que mexem na configuração
 * do processo ({@code central_numero_invalido_bloqueia_as_oito}, {@code central_numero_de_outra_pessoa_tira_o_dono_do_banco},
 * {@code sem_url_ou_token_nada_sai} e {@code conversa_de_grupo_do_proprio_dono_recusa}) estão em CentralNumeroInvalidoTest,
 * CentralNumeroDefinidoTest, CentralSemUrlTest, CentralSemTokenTest e CentralSoNoDonoTest, que agora iteram as 37.
 */
@Timeout(600)
class CentralInvestimentosQaTest extends BaseDaCentral11c {

	static final List<String> ESCRITAS = CentralInvestimentosTest.ESCRITAS_48;
	static final List<String> LEITURAS = CentralInvestimentosTest.LEITURAS_48;
	static final BigInteger DOIS_63 = BigInteger.TWO.pow(63);

	@BeforeEach
	void meioDiaEmBrasilia() {
		relogio.definir(Instant.parse("2026-10-12T15:00:00Z"));
	}

	static Map<String, Object> args48(String nome) {
		return CentralInvestimentosTest.args48(nome);
	}

	static Map<String, Object> lancar(Object... pares) {
		var base = entrada("tipo", "COMPRA", "ativo", "BTC");
		base.putAll(entrada(pares));
		return base;
	}

	static Stream<String> escritas() {
		return ESCRITAS.stream();
	}

	static Stream<String> leituras() {
		return LEITURAS.stream();
	}

	static Stream<String> todas() {
		return Stream.concat(ESCRITAS.stream(), LEITURAS.stream());
	}

	static Stream<Arguments> produto(List<String> nomes, List<?> outros) {
		var l = new ArrayList<Arguments>();
		for (String n : nomes) {
			for (Object o : outros) {
				l.add(Arguments.of(n, o));
			}
		}
		return l.stream();
	}

	// --- CA48.1: tipo, grandezas, subtipo ---

	// port: test_qa_spec48.py::test_ca48_1_tipo_em_minuscula_e_normalizado
	@ParameterizedTest
	@MethodSource("tiposEmMinuscula")
	void ca11c_12_tipo_em_minuscula_e_normalizado(String tipo, String esperado) throws Exception {
		var a = entrada("tipo", tipo, "ativo", "X", "valor", "1");
		if (!esperado.equals("PROVENTO")) {
			a.put("quantidade", "1");
		}
		rodar("central_movimentacao_lancar", a);
		assertThat(corpo(unicoPedido()).get("tipo").asString()).isEqualTo(esperado);
	}

	static Stream<Arguments> tiposEmMinuscula() {
		return Stream.of(Arguments.of("compra", "COMPRA"), Arguments.of("  Venda ", "VENDA"), Arguments.of("provento", "PROVENTO"));
	}

	static Stream<Object> tiposForaDoEnum() {
		return Stream.of("APORTE", "RETIRADA", "EVENTO", "DESPESA", "", "  ", null, 5, List.of("COMPRA"), Map.of("a", 1), true);
	}

	// port: test_qa_spec48.py::test_ca48_1_tipo_fora_do_enum_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("tiposForaDoEnum")
	void ca11c_12_tipo_fora_do_enum_nao_chama_a_central(Object tipo) {
		recusaLocal("central_movimentacao_lancar", "Tipo inválido", entrada("tipo", tipo, "ativo", "X", "valor", "1", "quantidade", "1"));
	}

	static Stream<Arguments> paresDeGrandezas() {
		var l = new ArrayList<Arguments>();
		for (String tipo : List.of("COMPRA", "VENDA")) {
			for (String falta : List.of("quantidade", "precoUnitario", "valor")) {
				l.add(Arguments.of(tipo, falta));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec48.py::test_ca48_1_com_duas_das_tres_grandezas_qualquer_par_serve
	@ParameterizedTest
	@MethodSource("paresDeGrandezas")
	void ca11c_12_com_duas_das_tres_grandezas_qualquer_par_serve(String tipo, String falta) throws Exception {
		var todas = entrada("quantidade", "2", "precoUnitario", "10", "valor", "20");
		todas.remove(falta);
		var a = lancar("tipo", tipo);
		a.putAll(todas);
		rodar("central_movimentacao_lancar", a);
		var enviado = corpo(unicoPedido());
		todas.keySet().forEach(k -> assertThat(enviado.has(k)).as(k).isTrue());
		assertThat(enviado.has(falta)).isFalse();
	}

	// port: test_qa_spec48.py::test_ca48_1_com_uma_grandeza_so_e_recusado_sem_chamar
	@ParameterizedTest
	@ValueSource(strings = { "quantidade", "precoUnitario", "valor" })
	void ca11c_12_com_uma_grandeza_so_e_recusado_sem_chamar(String so) {
		recusaLocal("central_movimentacao_lancar", "duas destas três", lancar(so, "10"));
	}

	// port: test_qa_spec48.py::test_ca48_1_com_as_tres_grandezas_manda_as_tres
	@Test
	void ca11c_12_com_as_tres_grandezas_manda_as_tres() throws Exception {
		rodar("central_movimentacao_lancar", lancar("quantidade", "2", "precoUnitario", "10", "valor", "20", "taxas", "1"));
		assertThat(unicoPedido().texto()).isEqualTo(j("{'tipo':'COMPRA','ativo':'BTC','data':'" + HOJE
				+ "','quantidade':'2','precoUnitario':'10','taxas':'1','valor':'20'}"));
	}

	// port: test_qa_spec48.py::test_ca48_1_grandeza_zerada_nao_conta_como_informada
	@Test
	void ca11c_12_grandeza_zerada_nao_conta_como_informada() {
		recusaLocal("central_movimentacao_lancar", lancar("quantidade", "5", "precoUnitario", "0"));
		recusaLocal("central_movimentacao_lancar", "duas destas três", lancar("quantidade", "5", "valor", null, "precoUnitario", " "));
	}

	static Stream<Arguments> tiposDeValorSo() {
		var l = new ArrayList<Arguments>();
		for (String tipo : List.of("PROVENTO", "APLICACAO", "RESGATE")) {
			l.add(Arguments.of(tipo, entrada()));
			l.add(Arguments.of(tipo, entrada("valor", " ")));
			l.add(Arguments.of(tipo, entrada("valor", null)));
		}
		return l.stream();
	}

	// port: test_qa_spec48.py::test_ca48_1_provento_aplicacao_resgate_sem_valor_recusam
	@ParameterizedTest
	@MethodSource("tiposDeValorSo")
	void ca11c_12_provento_aplicacao_resgate_sem_valor_recusam(String tipo, Map<String, Object> extra) {
		var a = entrada("tipo", tipo, "ativo", "X");
		a.putAll(extra);
		recusaLocal("central_movimentacao_lancar", "precisa do valor", a);
	}

	static Stream<Arguments> quantidadeEPrecoSoEmCompraEVenda() {
		var l = new ArrayList<Arguments>();
		for (String tipo : List.of("PROVENTO", "APLICACAO", "RESGATE")) {
			l.add(Arguments.of(tipo, entrada("quantidade", "1")));
			l.add(Arguments.of(tipo, entrada("precoUnitario", "3")));
		}
		return l.stream();
	}

	// port: test_qa_spec48.py::test_ca48_1_quantidade_e_preco_so_em_compra_e_venda
	@ParameterizedTest
	@MethodSource("quantidadeEPrecoSoEmCompraEVenda")
	void ca11c_12_quantidade_e_preco_so_em_compra_e_venda(String tipo, Map<String, Object> extra) {
		var a = entrada("tipo", tipo, "ativo", "X", "valor", "10");
		a.putAll(extra);
		recusaLocal("central_movimentacao_lancar", "mande só o valor", a);
	}

	// port: test_qa_spec48.py::test_ca48_1_subtipo_fora_de_provento_e_recusado
	@ParameterizedTest
	@ValueSource(strings = { "COMPRA", "VENDA", "APLICACAO", "RESGATE" })
	void ca11c_12_subtipo_fora_de_provento_e_recusado(String tipo) {
		var a = entrada("tipo", tipo, "ativo", "X", "valor", "10", "subtipo", "DIVIDENDO");
		if (tipo.equals("COMPRA") || tipo.equals("VENDA")) {
			a.put("quantidade", "1");
		}
		recusaLocal("central_movimentacao_lancar", "só vale em PROVENTO", a);
	}

	// port: test_qa_spec48.py::test_ca48_1_provento_com_subtipo_em_minuscula_sobe_em_maiusculas
	@Test
	void ca11c_12_provento_com_subtipo_em_minuscula_sobe_em_maiusculas() throws Exception {
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "BBAS3", "valor", "32,10", "subtipo", " jcp ");
		assertThat(corpo(unicoPedido()).get("subtipo").asString()).isEqualTo("JCP");
	}

	static Stream<Arguments> quantidadesValidas() {
		return Stream.of(Arguments.of("0,00083333", "0.00083333"), Arguments.of("0,001", "0.001"), Arguments.of("12,5", "12.5"),
				Arguments.of(0.00083333, "0.00083333"), Arguments.of(1e-08, "0.00000001"), Arguments.of("1.000,5", "1000.5"),
				Arguments.of("0.5", "0.5"), Arguments.of(3, "3"), Arguments.of("007", "7"));
	}

	// port: test_qa_spec48.py::test_ca48_1_quantidades_validas_ficam_canonicas
	@ParameterizedTest
	@MethodSource("quantidadesValidas")
	void ca11c_12_quantidades_validas_ficam_canonicas(Object quantidade, String esperado) throws Exception {
		rodar("central_movimentacao_lancar", lancar("quantidade", quantidade, "valor", "100"));
		assertThat(corpo(unicoPedido()).get("quantidade").asString()).isEqualTo(esperado);
	}

	static Stream<Arguments> quantidadesInvalidas() {
		return Stream.of(Arguments.of("1.000", "ambíguo"), Arguments.of("1,000", "ambíguo"), Arguments.of("10.000", "ambíguo"),
				Arguments.of("0,123456789", "casas decimais"), Arguments.of(1e-09, "casas decimais"), Arguments.of("0.000000001", "casas decimais"),
				Arguments.of("1e3", "notação científica"), Arguments.of("1E-3", "notação científica"), Arguments.of("2.5e2", "notação científica"),
				Arguments.of("-1", "negativo"), Arguments.of("-0,5", "negativo"), Arguments.of(-3, "negativo"), Arguments.of("-0", "negativo"),
				Arguments.of("0", "zero"), Arguments.of("0,0", "zero"), Arguments.of(0, "zero"), Arguments.of(0.0, "zero"),
				Arguments.of("0.00000000", "zero"), Arguments.of("abc", "não é um número"), Arguments.of("1,2,3", "ambíguo"),
				Arguments.of("dez", "não é um número"), Arguments.of("NaN", "não é um número"), Arguments.of("Infinity", "não é um número"),
				Arguments.of(Double.POSITIVE_INFINITY, "inválido"), Arguments.of(Double.NaN, "inválido"), Arguments.of("٣", "não é um número"),
				Arguments.of("１２", "não é um número"));
	}

	// port: test_qa_spec48.py::test_ca48_1_quantidades_invalidas_nao_chamam_a_central
	@ParameterizedTest
	@MethodSource("quantidadesInvalidas")
	void ca11c_12_quantidades_invalidas_nao_chamam_a_central(Object quantidade, String trecho) {
		recusaLocal("central_movimentacao_lancar", trecho, lancar("quantidade", quantidade, "valor", "100"));
	}

	// port: test_qa_spec48.py::test_ca48_1_preco_aceita_seis_casas_e_recusa_sete
	@ParameterizedTest
	@MethodSource("precos")
	void ca11c_12_preco_aceita_seis_casas_e_recusa_sete(String preco, boolean ok) throws Exception {
		var a = lancar("quantidade", "1", "precoUnitario", preco);
		if (ok) {
			rodar("central_movimentacao_lancar", a);
			assertThat(central.pedidos()).hasSize(1);
		}
		else {
			recusaLocal("central_movimentacao_lancar", "casas decimais", a);
		}
	}

	static Stream<Arguments> precos() {
		return Stream.of(Arguments.of("27,123456", true), Arguments.of("27,1234567", false), Arguments.of("0,000001", true),
				Arguments.of("0,0000001", false));
	}

	static Stream<Arguments> valoresEmReais() {
		return Stream.of(Arguments.of("2.300", "2300"), Arguments.of("R$ 500", "500"), Arguments.of("R$500,00", "500"),
				Arguments.of("R$ 2.300,50", "2300.5"), Arguments.of("1.234.567", "1234567"), Arguments.of("0,50", "0.5"),
				Arguments.of("0.500", "0.5"), Arguments.of(500, "500"), Arguments.of(12.5, "12.5"), Arguments.of("  3  ", "3"));
	}

	// port: test_qa_spec48.py::test_ca48_1_valor_em_reais_aceita_milhar_e_prefixo
	@ParameterizedTest
	@MethodSource("valoresEmReais")
	void ca11c_12_valor_em_reais_aceita_milhar_e_prefixo(Object valor, String esperado) throws Exception {
		rodar("central_movimentacao_lancar", "tipo", "APLICACAO", "ativo", "CDB", "valor", valor);
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo(esperado);
	}

	static Stream<Arguments> valoresEmReaisInvalidos() {
		return Stream.of(Arguments.of("2,300", "ambíguo"), Arguments.of("12.34.56", "ambíguo"), Arguments.of("1,2,3", "ambíguo"),
				Arguments.of("0,001", "no máximo 2 casas"), Arguments.of("R$ -5", "negativo"), Arguments.of("R$ 0", "zero"),
				Arguments.of("1e3", "notação científica"), Arguments.of("cinco", "não é um número"), Arguments.of("2.30", "ok"));
	}

	// port: test_qa_spec48.py::test_ca48_1_valor_em_reais_invalido
	@ParameterizedTest
	@MethodSource("valoresEmReaisInvalidos")
	void ca11c_12_valor_em_reais_invalido(String valor, String trecho) throws Exception {
		if (trecho.equals("ok")) {
			rodar("central_movimentacao_lancar", "tipo", "APLICACAO", "ativo", "CDB", "valor", valor);
			assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo("2.3");
			return;
		}
		recusaLocal("central_movimentacao_lancar", trecho, entrada("tipo", "APLICACAO", "ativo", "CDB", "valor", valor));
	}

	// port: test_qa_spec48.py::test_ca48_1_taxas_zero_tem_resposta_clara_e_nunca_lanca_excecao_estranha
	@Test
	void ca11c_12_taxas_zero_tem_resposta_clara_e_nunca_lanca_excecao_estranha() {
		var e = recusa("central_movimentacao_lancar", lancar("quantidade", "1", "valor", "10", "taxas", "0"));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(e.getMessage().toLowerCase()).contains("taxas");
		semPedidos();
	}

	// port: test_qa_spec48.py::test_ca48_1_taxas_com_duas_casas_ok_e_tres_recusado
	@Test
	void ca11c_12_taxas_com_duas_casas_ok_e_tres_recusado() throws Exception {
		rodar("central_movimentacao_lancar", lancar("quantidade", "1", "valor", "10", "taxas", "0,05"));
		assertThat(corpo(unicoPedido()).get("taxas").asString()).isEqualTo("0.05");
		assertThat(recusa("central_movimentacao_lancar", lancar("quantidade", "1", "valor", "10", "taxas", "0,055")).getMessage())
			.contains("casas decimais");
		assertThat(central.pedidos()).hasSize(1);
	}

	// --- data: futura, virada de dia em Brasília ---

	// port: test_qa_spec48.py::test_ca48_1_virada_de_dia_em_brasilia_usa_hoje_do_fuso_e_nao_do_utc
	@Test
	void ca11c_6_virada_de_dia_em_brasilia_usa_hoje_do_fuso_e_nao_do_utc() throws Exception {
		relogio.definir(Instant.parse("2026-10-13T02:59:59Z")); // 23:59:59 de 12/10 em Brasília
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1");
		assertThat(corpo(pedido(0)).get("data").asString()).isEqualTo("2026-10-12");
		var e = recusa("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "data", "2026-10-13");
		assertThat(e.getMessage()).isEqualTo("Data '2026-10-13' no futuro: a Central não aceita data depois de hoje (12/10/2026).");
		assertThat(central.pedidos()).hasSize(1);
		relogio.definir(Instant.parse("2026-10-13T03:00:00Z")); // 00:00 de 13/10 em Brasília
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "data", "2026-10-13");
		assertThat(corpo(central.pedidos().getLast()).get("data").asString()).isEqualTo("2026-10-13");
	}

	static Stream<Arguments> escritasComData() {
		return Stream.of(Arguments.of("central_movimentacao_lancar", entrada("tipo", "PROVENTO", "ativo", "X", "valor", "1")),
				Arguments.of("central_movimentacao_editar", entrada("id", 1)), Arguments.of("central_saldo_manual", entrada("ativo", "X", "valor", "1")),
				Arguments.of("central_snapshot", entrada()));
	}

	// port: test_qa_spec48.py::test_ca48_1_data_de_amanha_em_brasilia_e_futura_em_todas
	@ParameterizedTest
	@MethodSource("escritasComData")
	void ca11c_6_data_de_amanha_em_brasilia_e_futura_em_todas(String nome, Map<String, Object> args) {
		relogio.definir(Instant.parse("2026-10-13T02:30:00Z")); // ainda 12/10 em Brasília
		var a = new LinkedHashMap<>(args);
		a.put("data", "2026-10-13");
		recusaLocal(nome, "no futuro", a);
		for (Object estranha : List.<Object>of("9999-12-31", "2026-10-12T10:00:00", "12/10/2026", "2026-1-5", 20261012, "2026-02-30", "0000-01-01")) {
			var b = new LinkedHashMap<>(args);
			b.put("data", estranha);
			assertThat(ehErroCentral(recusa(nome, b))).as(String.valueOf(estranha)).isTrue();
		}
		semPedidos();
	}

	// port: test_qa_spec48.py::test_ca48_1_data_no_passado_remoto_passa_e_espacos_sao_aparados
	@Test
	void ca11c_12_data_no_passado_remoto_passa_e_espacos_sao_aparados() throws Exception {
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "data", " 1999-12-31 ");
		assertThat(corpo(unicoPedido()).get("data").asString()).isEqualTo("1999-12-31");
	}

	// --- ativo: vazio, 121, surrogate, emoji, unicode ---

	static Stream<Object> ativosVaziosOuErrados() {
		return Stream.of(null, "", "   ", "\t", 5, List.of("BBAS3"), true);
	}

	// port: test_qa_spec48.py::test_ca48_1_ativo_vazio_ou_de_tipo_errado
	@ParameterizedTest
	@MethodSource("ativosVaziosOuErrados")
	void ca11c_12_ativo_vazio_ou_de_tipo_errado(Object ativo) {
		recusaLocal("central_movimentacao_lancar", lancar("ativo", ativo, "valor", "1", "quantidade", "1"));
	}

	static Stream<Arguments> ativosLimites() {
		return Stream.of(Arguments.of("X".repeat(120), true), Arguments.of("X".repeat(121), false), Arguments.of("😀".repeat(60), true),
				Arguments.of("😀".repeat(61), false), Arguments.of("é".repeat(120), true), Arguments.of("é".repeat(121), false),
				Arguments.of("Petrobrás PN 🚀", true), Arguments.of("a b", false), Arguments.of("a\u0085b", false), Arguments.of("a\u0000", false),
				Arguments.of("\ud83d", false), Arguments.of("a\ud800b", false), Arguments.of("\udc00x", false), Arguments.of("日本株", true),
				Arguments.of("a‎b", true));
	}

	// port: test_qa_spec48.py::test_ca48_1_ativo_limites_e_unicode
	@ParameterizedTest
	@MethodSource("ativosLimites")
	void ca11c_12_ativo_limites_e_unicode(String ativo, boolean ok) throws Exception {
		var a = lancar("ativo", ativo, "valor", "1", "quantidade", "1");
		if (ok) {
			rodar("central_movimentacao_lancar", a);
			assertThat(corpo(unicoPedido()).get("ativo").asString()).isEqualTo(ativo.strip());
		}
		else {
			recusaLocal("central_movimentacao_lancar", a);
		}
	}

	// port: test_qa_spec48.py::test_ca48_1_obs_de_1000_unidades_utf16_passa_e_1001_nao
	@Test
	void ca11c_12_obs_de_1000_unidades_utf16_passa_e_1001_nao() throws Exception {
		rodar("central_movimentacao_lancar", lancar("valor", "1", "quantidade", "1", "obs", "x".repeat(1000)));
		assertThat(recusa("central_movimentacao_lancar", lancar("valor", "1", "quantidade", "1", "obs", "😀".repeat(501))).getMessage()).contains("1000");
		assertThat(ehErroCentral(recusa("central_movimentacao_lancar", lancar("valor", "1", "quantidade", "1", "obs", 123)))).isTrue();
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_qa_spec48.py::test_ca48_1_corpo_enviado_e_json_valido_utf8_com_ativo_unicode
	@Test
	void ca11c_12_corpo_enviado_e_json_valido_utf8_com_ativo_unicode() throws Exception {
		rodar("central_movimentacao_lancar", lancar("ativo", "Itaú 😀", "valor", "1", "quantidade", "1", "obs", "ação\n2ª linha"));
		var enviado = ServidorLoopback.JSON.readTree(new String(unicoPedido().corpo(), StandardCharsets.UTF_8));
		assertThat(enviado.get("ativo").asString()).isEqualTo("Itaú 😀");
		assertThat(enviado.get("obs").asString()).isEqualTo("ação\n2ª linha");
	}

	// --- CA48.2: consulta ---

	static Stream<Arguments> limitesValidos() {
		return Stream.of(Arguments.of(1, "1"), Arguments.of(50, "50"), Arguments.of("50", "50"), Arguments.of(50.0, "50"), Arguments.of(" 7 ", "7"));
	}

	// port: test_qa_spec48.py::test_ca48_2_limite_nos_extremos_validos
	@ParameterizedTest
	@MethodSource("limitesValidos")
	void ca11c_13_limite_nos_extremos_validos(Object limite, String ok) throws Exception {
		rodar("central_movimentacoes", "limite", limite);
		assertThat(unicoPedido().params().get("limite")).isEqualTo(ok);
	}

	static Stream<Object> limitesInvalidos() {
		return Stream.of(0, -1, 51, 1L << 31, "0", "51", "1e2", "10.5", 50.5, "+5", "٣", List.of(5), Map.of("a", 1), Double.NaN, true);
	}

	// port: test_qa_spec48.py::test_ca48_2_limite_fora_da_faixa_ou_malformado
	@ParameterizedTest
	@MethodSource("limitesInvalidos")
	void ca11c_13_limite_fora_da_faixa_ou_malformado(Object limite) {
		recusaLocal("central_movimentacoes", "Limite inválido", entrada("limite", limite));
	}

	// port: test_qa_spec48.py::test_ca48_2_desde_depois_de_ate_nunca_estoura_e_ou_recusa_ou_deixa_a_central_decidir (a spec 11c fixa: recusa)
	@Test
	void ca11c_13_desde_depois_de_ate_e_recusado_sem_chamar() {
		var e = recusaLocal("central_movimentacoes", entrada("desde", "2026-10-12", "ate", "2026-01-01"));
		assertThat(e.getMessage()).isEqualTo("Período inválido: desde (2026-10-12) é depois de ate (2026-01-01).");
	}

	static Stream<Arguments> datasMalformadas() {
		var l = new ArrayList<Arguments>();
		for (String campo : List.of("desde", "ate")) {
			for (Object data : List.<Object>of("2026-13-01", "2026-00-10", "ontem", "2026-10-12T00:00", 20261012, "2026/10/12", "２０２６-10-12")) {
				l.add(Arguments.of(campo, data));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec48.py::test_ca48_2_datas_malformadas
	@ParameterizedTest
	@MethodSource("datasMalformadas")
	void ca11c_13_datas_malformadas(String campo, Object data) {
		recusaLocal("central_movimentacoes", "Data inválida", entrada(campo, data));
	}

	// port: test_qa_spec48.py::test_ca48_2_consulta_aceita_data_futura_porque_so_filtra
	@Test
	void ca11c_13_consulta_aceita_data_futura_porque_so_filtra() throws Exception {
		rodar("central_movimentacoes", "ate", "2026-12-31");
		assertThat(unicoPedido().params().get("ate")).isEqualTo("2026-12-31");
	}

	static Stream<Object> tiposInvalidosNaConsulta() {
		return Stream.of("", "COMPRAS", "buy", "DESPESA", 3, List.of("COMPRA"), "COMPRA;VENDA");
	}

	// port: test_qa_spec48.py::test_ca48_2_tipo_invalido_na_consulta
	@ParameterizedTest
	@MethodSource("tiposInvalidosNaConsulta")
	void ca11c_13_tipo_invalido_na_consulta(Object tipo) throws Exception {
		if ("".equals(tipo)) {
			rodar("central_movimentacoes", "tipo", tipo); // vazio = sem filtro
			assertThat(unicoPedido().params()).doesNotContainKey("tipo");
			return;
		}
		recusaLocal("central_movimentacoes", "Tipo inválido", entrada("tipo", tipo));
	}

	// port: test_qa_spec48.py::test_ca48_2_filtro_ativo_unicode_chega_codificado_e_integro
	@Test
	void ca11c_13_filtro_ativo_unicode_chega_codificado_e_integro() throws Exception {
		rodar("central_movimentacoes", "ativo", "Itaú & Cia = 😀 ?x=1");
		var p = unicoPedido();
		assertThat(p.params().get("ativo")).isEqualTo("Itaú & Cia = 😀 ?x=1");
		assertThat(p.params()).hasSize(1);
		assertThat(p.query()).isEqualTo("ativo=Ita%C3%BA+%26+Cia+%3D+%F0%9F%98%80+%3Fx%3D1");
	}

	// port: test_qa_spec48.py::test_ca48_2_item_que_nao_e_editavel_chega_com_motivo_nos_dados
	@Test
	void ca11c_13_item_que_nao_e_editavel_chega_com_motivo_nos_dados() throws Exception {
		responderJson(200, mapa("texto", "1", "itens", List.of(mapa("id", 7, "editavel", false, "motivo", "mes_fechado", "texto", "x")), "total", 1));
		String saida = rodar("central_movimentacoes");
		assertThat(saida).contains("\"editavel\":false").contains("\"motivo\":\"mes_fechado\"");
	}

	static Stream<Arguments> listasEnormes() {
		return Stream.of(Arguments.of(1, 10), Arguments.of(60, 80), Arguments.of(300, 200), Arguments.of(200, 600), Arguments.of(1000, 30),
				Arguments.of(50, 5900), Arguments.of(5, 7000));
	}

	// port: test_qa_spec48.py::test_ca48_2_lista_enorme_nunca_trunca_id_nem_item
	@ParameterizedTest
	@MethodSource("listasEnormes")
	void ca11c_15_lista_enorme_nunca_trunca_id_nem_item(int n, int tam) throws Exception {
		var itens = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < n; i++) {
			itens.add(mapa("id", 1_000_000_000 + i, "tipo", "COMPRA", "ativo", "BBAS3", "texto", "t".repeat(tam), "editavel", true));
		}
		responderJson(200, mapa("texto", "TXT ".repeat(500), "itens", itens, "total", n));
		String saida = rodar("central_movimentacoes", "limite", 50);
		String[] partes = saida.split("\n\nDados: ", 2);
		assertThat(partes[0]).isEqualTo("TXT ".repeat(500).strip());
		String resto = partes[1];
		assertThat(resto).as("cortou os dados no meio de um item").doesNotEndWith("… (cortado)");
		int omitidos = 0;
		if (resto.endsWith("itens não mostrados: refine a busca)")) {
			int corte = resto.lastIndexOf(" (");
			omitidos = Integer.parseInt(resto.substring(corte + 2).split(" ")[0]);
			resto = resto.substring(0, corte);
		}
		JsonNode dados = ServidorLoopback.JSON.readTree(resto);
		int mostrados = dados.get("itens").size();
		for (int i = 0; i < mostrados; i++) {
			assertThat(dados.get("itens").get(i)).isEqualTo(ServidorLoopback.JSON.valueToTree(itens.get(i)));
		}
		assertThat(mostrados + omitidos).isEqualTo(n);
		assertThat(dados.get("total").asInt()).isEqualTo(n);
	}

	// port: test_qa_spec48.py::test_ca48_2_lista_enorme_com_duas_listas_e_escalares_grandes_mantem_ids_inteiros
	@Test
	void ca11c_15_duas_listas_e_escalares_grandes_mantem_ids_inteiros() throws Exception {
		var itens = new ArrayList<Map<String, Object>>();
		var outros = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < 100; i++) {
			itens.add(mapa("id", 5000 + i, "texto", "z".repeat(150), "editavel", true));
			outros.add(mapa("id", 9000 + i, "texto", "y".repeat(150)));
		}
		responderJson(200, mapa("texto", "T", "itens", itens, "linhas", outros, "total", 100));
		String saida = rodar("central_movimentacoes");
		String resto = saida.split("Dados: ", 2)[1];
		JsonNode dados = ServidorLoopback.JSON.readTree(resto.substring(0, resto.lastIndexOf(" (")));
		for (int i = 0; i < dados.get("itens").size(); i++) {
			assertThat(dados.get("itens").get(i)).isEqualTo(ServidorLoopback.JSON.valueToTree(itens.get(i)));
		}
		for (int i = 0; i < dados.get("linhas").size(); i++) {
			assertThat(dados.get("linhas").get(i)).isEqualTo(ServidorLoopback.JSON.valueToTree(outros.get(i)));
		}
	}

	// port: test_qa_spec48.py::test_ca48_2_resposta_sem_itens_e_so_texto
	@Test
	void ca11c_15_resposta_sem_itens_e_so_texto() throws Exception {
		responderJson(200, mapa("texto", "Nenhuma movimentação nos últimos 30 dias."));
		assertThat(rodar("central_movimentacoes")).isEqualTo("Nenhuma movimentação nos últimos 30 dias.");
	}

	// port: test_qa_spec48.py::test_ca48_2_resposta_vazia_ou_lista_na_raiz_nao_estoura
	@Test
	void ca11c_15_resposta_vazia_ou_lista_na_raiz_nao_estoura() throws Exception {
		responderJson(200, mapa());
		assertThat(rodar("central_movimentacoes")).contains("não devolveu dados");
		responderSempre(Resp.json(200, "[{\"id\":1}]"));
		assertThat(ehErroCentral(recusa("central_movimentacoes"))).isTrue();
	}

	// --- CA48.3: editar ---

	static Stream<Object> idsInvalidos() {
		return java.util.Arrays.<Object>asList(null, "", " ", 0, -5, "0", "-1", "1/../2", "31/", "31?x=1", "31#a", "%2e%2e", "1 2", "1e2", DOIS_63,
				BigInteger.TWO.pow(64), 31.5, "31.5", true, false, List.of(31), Map.of("id", 31), "٣١", "３１", Double.NaN,
				Double.POSITIVE_INFINITY).stream();
	}

	// port: test_qa_spec48.py::test_ca48_3_id_invalido_na_edicao_e_na_exclusao
	@ParameterizedTest
	@MethodSource("idsInvalidos")
	void ca11c_9_id_invalido_na_edicao_e_na_exclusao(Object id) {
		recusaLocal("central_movimentacao_editar", "Id da movimentação inválido", entrada("id", id, "valor", "1"));
		recusaLocal("central_movimentacao_excluir", "Id da movimentação inválido", entrada("id", id));
	}

	static Stream<Arguments> idsValidos() {
		return Stream.of(Arguments.of(1, "/movimentacoes/1"), Arguments.of("0031", "/movimentacoes/31"), Arguments.of(31.0, "/movimentacoes/31"),
				Arguments.of(DOIS_63.subtract(BigInteger.ONE), "/movimentacoes/" + DOIS_63.subtract(BigInteger.ONE)),
				Arguments.of(" 42 ", "/movimentacoes/42"));
	}

	// port: test_qa_spec48.py::test_ca48_3_id_valido_vira_caminho_numerico
	@ParameterizedTest
	@MethodSource("idsValidos")
	void ca11c_9_id_valido_vira_caminho_numerico(Object id, String caminho) throws Exception {
		rodar("central_movimentacao_editar", "id", id, "valor", "1");
		rodar("central_movimentacao_excluir", "id", id);
		assertThat(central.pedidos().stream().map(p -> p.caminho()).toList()).containsExactly(PREFIXO + caminho, PREFIXO + caminho);
	}

	// port: test_qa_spec48.py::test_ca48_3_editar_com_tipo_mesmo_igual_ao_atual_e_recusado_antes_do_id
	@Test
	void ca11c_13_editar_com_tipo_igual_ao_atual_e_recusado_antes_do_id() {
		recusaLocal("central_movimentacao_editar", "não muda", entrada("id", "lixo", "tipo", "COMPRA"));
		recusaLocal("central_movimentacao_editar", "não muda", entrada("id", 1, "tipo", ""));
	}

	static Stream<Map<String, Object>> semNenhumCampo() {
		return Stream.of(entrada(), entrada("limpar", null), entrada("limpar", List.of()), entrada("limpar", List.of("", " ")),
				entrada("obs", " "), entrada("ativo", null), entrada("valor", ""));
	}

	// port: test_qa_spec48.py::test_ca48_3_editar_sem_nenhum_campo
	@ParameterizedTest
	@MethodSource("semNenhumCampo")
	void ca11c_13_editar_sem_nenhum_campo(Map<String, Object> args) {
		var a = entrada("id", 31);
		a.putAll(args);
		recusaLocal("central_movimentacao_editar", "Nada a alterar", a);
	}

	// port: test_qa_spec48.py::test_ca48_3_limpar_obs_e_taxas_viram_null_e_nao_vazam_outros_campos
	@Test
	void ca11c_13_limpar_obs_e_taxas_viram_null_e_nao_vazam_outros_campos() throws Exception {
		rodar("central_movimentacao_editar", "id", 31, "limpar", List.of("obs", " taxas "));
		assertThat(pedido(0).texto()).isEqualTo(j("{'obs':null,'taxas':null}"));
		rodar("central_movimentacao_editar", "id", 31, "limpar", "obs");
		assertThat(pedido(1).texto()).isEqualTo(j("{'obs':null}"));
	}

	static Stream<Arguments> limparMalformadoOuEmConflito() {
		return Stream.of(Arguments.of(List.of("valor"), entrada(), "só obs, taxas"), Arguments.of(List.of("tipo"), entrada(), "só obs, taxas"),
				Arguments.of(List.of("OBS"), entrada(), "só obs, taxas"),
				Arguments.of(List.of("obs"), entrada("obs", "novo"), "em limpar e também com valor"),
				Arguments.of(List.of("taxas"), entrada("taxas", "0,5"), "em limpar e também com valor"),
				Arguments.of(List.of("taxas"), entrada("taxas", "0"), "em limpar e também com valor"),
				Arguments.of(Map.of("obs", 1), entrada(), "limpar inválido"), Arguments.of(java.util.Arrays.asList((Object) null), entrada(), "limpar inválido"),
				Arguments.of(5, entrada(), "limpar inválido"), Arguments.of(List.of(List.of("obs")), entrada(), "limpar inválido"));
	}

	// port: test_qa_spec48.py::test_ca48_3_limpar_malformado_ou_em_conflito
	@ParameterizedTest
	@MethodSource("limparMalformadoOuEmConflito")
	void ca11c_13_limpar_malformado_ou_em_conflito(Object limpar, Map<String, Object> args, String trecho) {
		var a = entrada("id", 31, "limpar", limpar);
		a.putAll(args);
		recusaLocal("central_movimentacao_editar", trecho, a);
	}

	// port: test_qa_spec48.py::test_ca48_3_editar_nao_zera_o_que_nao_foi_pedido
	@Test
	void ca11c_13_editar_nao_zera_o_que_nao_foi_pedido() throws Exception {
		rodar("central_movimentacao_editar", "id", 31, "obs", null, "taxas", null, "valor", "9");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'valor':'9'}"));
	}

	static Stream<Arguments> edicaoValidaOsMesmosCampos() {
		return Stream.of(Arguments.of(entrada("quantidade", "1.000"), "ambíguo"), Arguments.of(entrada("precoUnitario", "1,000"), "ambíguo"),
				Arguments.of(entrada("taxas", "2.300"), "ambíguo"), Arguments.of(entrada("quantidade", "0"), "zero"),
				Arguments.of(entrada("valor", "-1"), "negativo"), Arguments.of(entrada("precoUnitario", "0,1234567"), "casas decimais"),
				Arguments.of(entrada("subtipo", "\u0000"), "controle"), Arguments.of(entrada("ativo", "\ud800"), "inválido"),
				Arguments.of(entrada("obs", "a\u0007"), "controle"), Arguments.of(entrada("ativo", ""), "Nada a alterar"));
	}

	// port: test_qa_spec48.py::test_ca48_3_edicao_valida_os_mesmos_campos_do_lancar
	@ParameterizedTest
	@MethodSource("edicaoValidaOsMesmosCampos")
	void ca11c_13_edicao_valida_os_mesmos_campos_do_lancar(Map<String, Object> campos, String trecho) {
		var a = entrada("id", 31);
		a.putAll(campos);
		recusaLocal("central_movimentacao_editar", trecho, a);
	}

	// port: test_qa_spec48.py::test_ca48_3_editar_trocar_so_a_data_para_hoje_na_virada
	@Test
	void ca11c_13_editar_trocar_so_a_data_para_hoje_na_virada() throws Exception {
		relogio.definir(Instant.parse("2026-10-13T02:59:00Z"));
		rodar("central_movimentacao_editar", "id", 31, "data", "2026-10-12");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'data':'2026-10-12'}"));
	}

	// port: test_qa_spec48.py::test_ca48_3_edicao_nao_preenche_data_padrao
	@Test
	void ca11c_13_edicao_nao_preenche_data_padrao() throws Exception {
		rodar("central_movimentacao_editar", "id", 31, "valor", "5");
		assertThat(corpo(unicoPedido()).has("data")).isFalse();
	}

	// --- CA48.4: excluir ---

	// port: test_qa_spec48.py::test_ca48_4_excluir_nao_manda_corpo_nem_content_type_json
	@Test
	void ca11c_13_excluir_nao_manda_corpo_nem_content_type_json() throws Exception {
		rodar("central_movimentacao_excluir", "id", 31);
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("DELETE");
		assertThat(p.corpo()).isEmpty();
		assertThat(p.temHeader("content-type")).isFalse();
	}

	// port: test_qa_spec48.py::test_ca48_4_excluir_recusa_argumentos_a_mais_sem_chamar
	@ParameterizedTest
	@ValueSource(strings = { "tipo", "valor", "obs", "inventado" })
	void ca11c_13_excluir_recusa_argumentos_a_mais_sem_chamar(String campo) {
		var e = falha("central_movimentacao_excluir", convDoDono(), entrada("id", 31, campo, 1));
		assertThat(e.getMessage()).isEqualTo("central_movimentacao_excluir() got an unexpected keyword argument '" + campo + "'");
		semPedidos();
	}

	// --- CA48.5: saldo manual ---

	static Stream<Object> zerosEmQualquerGrafia() {
		return Stream.of("0", "-0", "0,00", "0.00", "000", "R$ 0", " 0 ", 0, 0.0, "0,0", "0.000");
	}

	// port: test_qa_spec48.py::test_ca48_5_zero_em_qualquer_grafia_vira_zero_exato
	@ParameterizedTest
	@MethodSource("zerosEmQualquerGrafia")
	void ca11c_14_zero_em_qualquer_grafia_vira_zero_exato(Object valor) throws Exception {
		if (valor instanceof String s && s.strip().startsWith("-")) {
			assertThat(recusa("central_saldo_manual", "ativo", "CDB", "valor", valor).getMessage()).contains("negativo");
			semPedidos();
			return;
		}
		rodar("central_saldo_manual", "ativo", "CDB", "valor", valor);
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo("0");
	}

	static Stream<Object> saldosNegativosOuEstranhos() {
		return Stream.of("-1", "-0,01", -1, -0.01, "R$ -5", "−5", "-1.000", "(5)");
	}

	// port: test_qa_spec48.py::test_ca48_5_saldo_negativo_ou_estranho_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("saldosNegativosOuEstranhos")
	void ca11c_14_saldo_negativo_ou_estranho_nao_chama_a_central(Object valor) {
		recusaLocal("central_saldo_manual", entrada("ativo", "CDB", "valor", valor));
	}

	// port: test_qa_spec48.py::test_ca48_5_saldo_negativo_diz_que_zero_vale
	@Test
	void ca11c_14_saldo_negativo_diz_que_zero_vale() {
		var e = recusaLocal("central_saldo_manual", "negativo", entrada("ativo", "CDB", "valor", "-1"));
		assertThat(e.getMessage()).isEqualTo("Saldo '-1' inválido: não pode ser negativo (zero vale: resgate total).");
	}

	static Stream<Arguments> saldosPositivos() {
		return Stream.of(Arguments.of("32.450", "32450"), Arguments.of("R$ 1.234,56", "1234.56"), Arguments.of("0,01", "0.01"), Arguments.of(10, "10"));
	}

	// port: test_qa_spec48.py::test_ca48_5_saldos_positivos
	@ParameterizedTest
	@MethodSource("saldosPositivos")
	void ca11c_14_saldos_positivos(Object valor, String esperado) throws Exception {
		rodar("central_saldo_manual", "ativo", "CDB", "valor", valor);
		assertThat(unicoPedido().texto()).isEqualTo(j("{'ativo':'CDB','valor':'" + esperado + "','data':'" + HOJE + "'}"));
	}

	// port: test_qa_spec48.py::test_ca48_5_saldo_zero_com_ativo_vazio_ainda_recusa_o_ativo
	@Test
	void ca11c_14_saldo_zero_com_ativo_vazio_ainda_recusa_o_ativo() {
		recusaLocal("central_saldo_manual", "Informe o ativo", entrada("ativo", "", "valor", "0"));
	}

	// port: test_qa_spec48.py::test_ca48_5_put_com_a_mesma_corrida_nao_dobra_chave
	@Test
	void ca11c_14_put_com_a_mesma_corrida_nao_dobra_chave() throws Exception {
		rodarComId("A", "central_saldo_manual", "ativo", "CDB", "valor", "1");
		rodarComId("B", "central_saldo_manual", "ativo", "CDB", "valor", "1");
		assertThat(central.chaves()).containsExactly("A:1", "B:1");
	}

	// --- CA48.6: snapshot ---

	static Stream<Object> atualizarCotacoesInvalido() {
		return Stream.of("true", "false", "True", "sim", 1, 0, "1", List.of(), Map.of(), "", " ");
	}

	// port: test_qa_spec48.py::test_ca48_6_atualizar_cotacoes_so_aceita_booleano_de_verdade
	@ParameterizedTest
	@MethodSource("atualizarCotacoesInvalido")
	void ca11c_14_atualizar_cotacoes_so_aceita_booleano_de_verdade(Object valor) {
		var e = recusa("central_snapshot", "atualizarCotacoes", valor);
		assertThat(e.getMessage()).contains("atualizarCotacoes");
		semPedidos();
	}

	// port: test_qa_spec48.py::test_ca48_6_none_vira_o_padrao_true_e_false_e_respeitado
	@Test
	void ca11c_14_nulo_vira_o_padrao_true_e_false_e_respeitado() throws Exception {
		rodar("central_snapshot", "atualizarCotacoes", null);
		rodarComId("Q2", "central_snapshot", "atualizarCotacoes", false);
		assertThat(central.pedidos().stream().map(p -> corpo(p).get("atualizarCotacoes").asBoolean(false)).toList()).containsExactly(true, false);
	}

	// port: test_qa_spec48.py::test_ca48_6_snapshot_da_virada_usa_hoje_de_brasilia
	@Test
	void ca11c_6_snapshot_da_virada_usa_hoje_de_brasilia() throws Exception {
		relogio.definir(Instant.parse("2026-11-01T02:59:59Z"));
		rodar("central_snapshot");
		assertThat(corpo(unicoPedido()).get("data").asString()).isEqualTo("2026-10-31");
	}

	// --- CA48.7: simular / independência ---

	static Stream<Object> simularInvalidos() {
		return Stream.of("0", "0,00", 0, "-1", -0.5, "3 mil", "três mil", "mil", "3k", "R$", "1e3", List.of(3000), true, "3.0.0.0");
	}

	// port: test_qa_spec48.py::test_ca48_7_simular_com_valor_invalido
	@ParameterizedTest
	@MethodSource("simularInvalidos")
	void ca11c_14_simular_com_valor_invalido(Object valor) {
		recusaLocal("central_simular_aporte", entrada("valor", valor));
	}

	static Stream<Arguments> simularValidos() {
		return Stream.of(Arguments.of("3.000", "3000"), Arguments.of("3000", "3000"), Arguments.of("3.000,50", "3000.5"), Arguments.of(3000.5, "3000.5"),
				Arguments.of("R$ 3.000", "3000"), Arguments.of("1.000.000", "1000000"), Arguments.of("0,01", "0.01"));
	}

	// port: test_qa_spec48.py::test_ca48_7_simular_valores_validos
	@ParameterizedTest
	@MethodSource("simularValidos")
	void ca11c_14_simular_valores_validos(Object valor, String esperado) throws Exception {
		rodar("central_simular_aporte", "valor", valor);
		assertThat(unicoPedido().params().get("valor")).isEqualTo(esperado);
	}

	// port: test_qa_spec48.py::test_ca48_7_simular_sem_argumento_pelo_executor_e_erro_claro
	@Test
	void ca11c_14_simular_sem_argumento_pelo_executor_e_erro_claro() {
		var e = recusaLocal("central_simular_aporte", "Informe o valor", entrada());
		assertThat(e.getMessage()).isEqualTo("Informe o valor do aporte em reais (ex.: 'onde coloco 3 mil?' vale 3000).");
	}

	// port: test_qa_spec48.py::test_ca48_7_independencia_ignora_o_corpo_de_texto_longo_mas_nao_o_texto
	@Test
	void ca11c_14_independencia_ignora_o_corpo_de_texto_longo_mas_nao_o_texto() throws Exception {
		responderJson(200, mapa("texto", "L".repeat(20000), "avisos", java.util.Collections.nCopies(10, "a")));
		assertThat(rodar("central_independencia")).startsWith("L".repeat(20000));
	}

	// --- CA48.8: respostas da Central ---

	static Stream<Object> sugestoesMalformadas() {
		return java.util.Arrays.<Object>asList(null, List.of(), "BBAS3", List.of(1, 2), List.of("  ", ""), java.util.Arrays.asList(null, "BBAS3"),
				Map.of("a", "b")).stream();
	}

	// port: test_qa_spec48.py::test_ca48_8_sugestoes_malformadas_nao_estouram
	@ParameterizedTest
	@MethodSource("sugestoesMalformadas")
	void ca11c_7_sugestoes_malformadas_nao_estouram(Object sugestoes) {
		responderJson(422, mapa("erro", "ativo_desconhecido", "mensagem", "Não achei.", "sugestoes", sugestoes));
		var e = recusa("central_movimentacao_lancar", args48("central_movimentacao_lancar"));
		assertThat(e.getMessage()).contains("Não achei.").contains("Pergunte ao usuário");
	}

	// port: test_qa_spec48.py::test_ca48_8_ativo_desconhecido_com_muitas_sugestoes_sem_exceção
	@Test
	void ca11c_7_ativo_desconhecido_com_muitas_sugestoes_sem_excecao() {
		var sugestoes = new ArrayList<String>();
		for (int i = 0; i < 500; i++) {
			sugestoes.add("ATIVO" + i);
		}
		responderJson(422, mapa("erro", "ativo_desconhecido", "mensagem", "Não achei.", "sugestoes", sugestoes));
		assertThat(recusa("central_saldo_manual", args48("central_saldo_manual")).getMessage()).contains("ATIVO0");
	}

	// port: test_qa_spec48.py::test_ca48_8_ativo_desconhecido_sem_mensagem_tem_texto_padrao
	@Test
	void ca11c_7_ativo_desconhecido_sem_mensagem_tem_texto_padrao() {
		responderJson(422, mapa("erro", "ativo_desconhecido"));
		assertThat(recusa("central_movimentacao_lancar", args48("central_movimentacao_lancar")).getMessage()).contains("HTTP 422");
	}

	// port: test_qa_spec48.py::test_ca48_8_nenhuma_escrita_diz_gravado_quando_a_central_recusa
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_7_nenhuma_escrita_diz_gravado_quando_a_central_recusa(String nome) {
		responderJson(422, mapa("erro", "tipo_incompativel", "mensagem", "COMPRA só em ativo de cotação."));
		var e = recusa(nome, args48(nome));
		assertThat(e.getMessage()).doesNotContain("gravado");
		assertThat(ehIncerto(e)).isFalse();
	}

	static Stream<Arguments> escritasEStatus() {
		return produto(ESCRITAS, List.of(404, 400, 403, 409, 413, 422));
	}

	// port: test_qa_spec48.py::test_ca48_8_4xx_sem_corpo_ou_nao_json_vira_erro_com_status
	@ParameterizedTest
	@MethodSource("escritasEStatus")
	void ca11c_7_4xx_sem_corpo_ou_nao_json_vira_erro_com_status(String nome, int status) {
		responderSempre(Resp.texto(status, "<html>nope</html>"));
		var e = recusa(nome, args48(nome));
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).contains("HTTP " + status);
	}

	// port: test_qa_spec48.py::test_ca48_8_404_de_id_inexistente_devolve_a_mensagem
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_7_404_de_id_inexistente_devolve_a_mensagem(String nome) {
		responderJson(404, mapa("erro", "nao_encontrada", "mensagem", "Movimentação 31 não encontrada."));
		assertThat(recusa(nome, args48(nome)).getMessage()).isEqualTo("Movimentação 31 não encontrada.");
	}

	// port: test_qa_spec48.py::test_ca48_8_401_diz_que_nada_foi_gravado_sem_o_token
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_7_401_diz_que_nada_foi_gravado_sem_o_token(String nome) {
		responderJson(401, mapa("erro", "token_invalido", "mensagem", "token " + TOKEN + " ruim"));
		var e = recusa(nome, args48(nome));
		assertThat(e.getMessage()).isEqualTo("A Central recusou o token do assistente (confira CENTRAL_TOKEN). Nada foi gravado.");
	}

	static Stream<Arguments> escritasEJsonQueNaoEObjeto() {
		return produto(ESCRITAS, List.of("[]", "\"texto\"", "null", "5"));
	}

	// port: test_qa_spec48.py::test_ca48_8_200_com_json_que_nao_e_objeto_e_incerto
	@ParameterizedTest
	@MethodSource("escritasEJsonQueNaoEObjeto")
	void ca11c_18_200_com_json_que_nao_e_objeto_e_incerto(String nome, String json) {
		responderSempre(Resp.json(200, json));
		assertThat(ehIncerto(recusa(nome, args48(nome)))).isTrue();
	}

	// port: test_qa_spec48.py::test_ca48_8_redirecionamento_nao_e_seguido_e_diz_que_nada_foi_feito
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_18_redirecionamento_nao_e_seguido_e_diz_que_nada_foi_feito(String nome) {
		responderSempre(Resp.vazio(302).com("Location", "http://servico.exemplo.test/"));
		var e = recusa(nome, args48(nome));
		assertThat(e.getMessage()).contains("redirecionamento");
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_qa_spec48.py::test_ca48_8_200_sem_descricao_usa_texto_padrao
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_8_200_sem_descricao_usa_texto_padrao(String nome) throws Exception {
		responderJson(200, mapa());
		String r = rodarComId("Q48", nome, args48(nome));
		String vazio = switch (nome) {
			case "central_movimentacao_lancar" -> "movimentação registrada";
			case "central_movimentacao_editar" -> "movimentação corrigida";
			case "central_movimentacao_excluir" -> "movimentação excluída";
			case "central_saldo_manual" -> "saldo registrado";
			default -> "snapshot gravado";
		};
		assertThat(r).isEqualTo("Feito na Central: " + vazio + ". Chave (para central_desfazer): Q48:1");
	}

	static Stream<Arguments> nadaMudouPorFerramenta() {
		var l = new ArrayList<Arguments>();
		for (String nome : List.of("central_movimentacao_editar", "central_saldo_manual", "central_movimentacao_excluir")) {
			for (String d : List.of("Nada mudou: igual.", "  nada mudou", "⚠ Nada mudou: igual", "- NADA MUDOU")) {
				l.add(Arguments.of(nome, d));
			}
		}
		return l.stream();
	}

	// port: test_qa_spec48.py::test_ca48_8_nada_mudou_com_200_nao_diz_feito
	@ParameterizedTest
	@MethodSource("nadaMudouPorFerramenta")
	void ca11c_8_nada_mudou_com_200_nao_diz_feito(String nome, String descricao) throws Exception {
		responderJson(200, mapa("descricao", descricao));
		String r = rodar(nome, args48(nome));
		assertThat(r).isEqualTo(descricao.strip()).doesNotContain("Feito na Central").doesNotContain("Chave");
	}

	// port: test_qa_spec48.py::test_ca48_8_a_palavra_nada_mudou_no_meio_nao_esconde_a_chave
	@Test
	void ca11c_8_a_palavra_nada_mudou_no_meio_nao_esconde_a_chave() throws Exception {
		responderJson(200, mapa("descricao", "Preço alterado; nada mudou no resto"));
		assertThat(rodar("central_movimentacao_editar", args48("central_movimentacao_editar"))).startsWith("Feito na Central");
	}

	static Stream<Arguments> leiturasEFalhas() {
		return produto(LEITURAS, List.of("timeout", "5xx", "queda", "ilegivel", "html422", "lista"));
	}

	// port: test_qa_spec48.py::test_ca48_8_leituras_nunca_dizem_que_pode_ter_sido_gravado
	@ParameterizedTest
	@MethodSource("leiturasEFalhas")
	void ca11c_18_leituras_nunca_dizem_que_pode_ter_sido_gravado(String nome, String falha) {
		responderSempre(switch (falha) {
			case "timeout" -> Resp.silencio();
			case "queda" -> Resp.fechar();
			case "5xx" -> Resp.texto(500, "boom");
			case "ilegivel" -> Resp.texto(200, "<html>");
			case "lista" -> Resp.json(200, "[1,2]");
			default -> Resp.texto(422, "<html>");
		});
		var e = recusa(nome, args48(nome));
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).doesNotContain("gravado");
		assertThat(e.getMessage().toLowerCase()).doesNotContain("não repita");
	}

	// port: test_qa_spec48.py::test_ca48_8_leitura_404_e_aviso_de_central_antiga_sem_excecao
	@ParameterizedTest
	@MethodSource("leituras")
	void ca11c_18_leitura_404_e_aviso_de_central_antiga_sem_excecao(String nome) throws Exception {
		responderJson(404, mapa());
		assertThat(rodar(nome, args48(nome))).contains("ainda não está disponível");
	}

	// port: test_qa_spec48.py::test_ca48_8_leitura_401_e_429_viram_erro_comum
	@ParameterizedTest
	@MethodSource("leituras")
	void ca11c_7_leitura_401_e_429_viram_erro_comum(String nome) {
		responderJson(401, mapa("erro", "token_invalido"));
		assertThat(recusa(nome, args48(nome)).getMessage()).contains("token");
		responderJson(429, mapa("erro", "limite_excedido", "mensagem", "Calma."));
		assertThat(recusa(nome, args48(nome)).getMessage()).contains("Muitas chamadas");
	}

	// port: test_qa_spec48.py::test_ca48_8_leituras_nao_mandam_chave_nem_corpo
	@ParameterizedTest
	@MethodSource("leituras")
	void ca11c_17_leituras_nao_mandam_chave_nem_corpo(String nome) throws Exception {
		rodar(nome, args48(nome));
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.temHeader("idempotency-key")).isFalse();
		assertThat(p.corpo()).isEmpty();
	}

	static final Map<String, Map<String, Object>> ABSURDO = Map.of("central_movimentacao_lancar", entrada("tipo", 3, "ativo", 5, "valor", Map.of("x", 1)),
			"central_movimentacao_editar", entrada("id", List.of(1), "valor", Map.of("x", 1)), "central_movimentacao_excluir", entrada("id", List.of(1)),
			"central_saldo_manual", entrada("ativo", 5, "valor", Map.of("x", 1)), "central_snapshot", entrada("data", 5),
			"central_movimentacoes", entrada("limite", "x"), "central_simular_aporte", entrada("valor", Map.of("x", 1)),
			"central_independencia", entrada());

	// port: test_qa_spec48.py::test_ca48_8_pelo_loop_argumento_de_tipo_errado_vira_tool_result_de_erro
	@ParameterizedTest
	@MethodSource("todas")
	void ca11c_18_pelo_laco_argumento_de_tipo_errado_vira_tool_result_de_erro(String nome) {
		var args = ABSURDO.get(nome);
		var res = rodarPelaConversa(DONO, mid("ABS"), chamada(nome, args));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		if (!args.isEmpty()) {
			assertThat(ehErro(res.getFirst())).isTrue();
			semPedidos();
		}
	}

	// --- CA48.9: idempotência ---

	// port: test_qa_spec48.py::test_ca48_9_409_chave_reutilizada_sem_original_nao_estoura
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_8_409_chave_reutilizada_sem_original_nao_estoura(String nome) throws Exception {
		responderJson(409, mapa("erro", "chave_reutilizada", "mensagem", "x"));
		String r = rodar(nome, args48(nome));
		assertThat(r).startsWith("Já estava feito na Central").contains("Não repita").doesNotContain("Feito na Central");
	}

	// port: test_qa_spec48.py::test_ca48_9_409_de_outro_erro_nao_e_tratado_como_replay
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_8_409_de_outro_erro_nao_e_tratado_como_replay(String nome) {
		responderJson(409, mapa("erro", "conflito", "mensagem", "Conflito de versão."));
		assertThat(recusa(nome, args48(nome)).getMessage()).isEqualTo("Conflito de versão.");
	}

	// port: test_qa_spec48.py::test_ca48_9_429_mantem_a_chave_para_a_retentativa
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_17_429_mantem_a_chave_para_a_retentativa(String nome) {
		central.roteiro(Resp.json(429, mapa("erro", "limite_excedido")), Resp.json(200, mapa("descricao", "ok")));
		var saidas = emTurno("M429", () -> exec(nome, args48(nome)), () -> exec(nome, args48(nome)));
		assertThat(saidas.get(0)).isInstanceOf(Exception.class);
		assertThat(saidas.get(1)).isInstanceOf(String.class);
		assertThat(central.chaves()).containsExactly("M429:1", "M429:1");
	}

	// port: test_qa_spec48.py::test_ca48_9_5xx_mantem_a_chave_e_422_libera
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_17_5xx_mantem_a_chave_e_422_libera(String nome) {
		central.roteiro(Resp.json(503, mapa()), Resp.json(422, mapa("erro", "x", "mensagem", "m")), Resp.json(200, mapa("descricao", "ok")));
		var passo = (Passo) () -> exec(nome, args48(nome));
		var saidas = emTurno("M5XX", passo, passo, passo);
		assertThat(ehIncerto((Exception) saidas.get(0))).isTrue();
		assertThat(ehErroCentral((Exception) saidas.get(1))).isTrue();
		assertThat(ehIncerto((Exception) saidas.get(1))).isFalse();
		assertThat(saidas.get(2)).isInstanceOf(String.class);
		var k = central.chaves();
		assertThat(k.get(0)).isEqualTo("M5XX:1");
		assertThat(k.get(1)).isEqualTo("M5XX:1");
		assertThat(k.get(2)).isEqualTo("M5XX:2");
	}

	// port: test_qa_spec48.py::test_ca48_9_escritas_diferentes_no_mesmo_turno_numeram_em_ordem
	@Test
	void ca11c_17_escritas_diferentes_no_mesmo_turno_numeram_em_ordem() {
		var passos = new ArrayList<Passo>();
		for (String nome : ESCRITAS) {
			passos.add(() -> exec(nome, args48(nome)));
		}
		emTurno("MSEQ", passos.toArray(new Passo[0]));
		assertThat(central.chaves()).containsExactly("MSEQ:1", "MSEQ:2", "MSEQ:3", "MSEQ:4", "MSEQ:5");
	}

	// port: test_qa_spec48.py::test_ca48_9_recusa_local_nao_gasta_numero_de_chave
	@Test
	void ca11c_17_recusa_local_nao_gasta_numero_de_chave() {
		var saidas = emTurno("MGASTO", () -> exec("central_movimentacao_lancar", entrada("tipo", "X")), () -> exec("central_snapshot", entrada()));
		assertThat(saidas.get(0)).isInstanceOf(Exception.class);
		assertThat(central.chaves()).containsExactly("MGASTO:1");
	}

	// port: test_qa_spec48.py::test_ca48_9_dois_turnos_concorrentes_nao_misturam_chaves (threads reais, com latch)
	@Test
	void ca11c_17_tres_turnos_concorrentes_nao_misturam_chaves() throws Exception {
		convDoDono();
		paralelo(turnoEm("CONC-A", "central_snapshot", args48("central_snapshot")),
				turnoEm("CONC-B", "central_saldo_manual", args48("central_saldo_manual")),
				turnoEm("CONC-C", "central_movimentacao_lancar", args48("central_movimentacao_lancar")));
		assertThat(central.chaves().stream().sorted().toList()).containsExactly("CONC-A:1", "CONC-B:1", "CONC-C:1");
	}

	// port: test_qa_spec48.py::test_ca48_9_mensagem_sem_id_gera_chave_aleatoria_diferente_a_cada_chamada
	@Test
	void ca11c_17_mensagem_sem_id_gera_chave_aleatoria_diferente_a_cada_chamada() throws Exception {
		exec("central_snapshot");
		exec("central_snapshot");
		var k = central.chaves();
		assertThat(k.get(0)).isNotEqualTo(k.get(1));
		assertThat(k.get(0)).endsWith(":1");
	}

	// port: test_qa_spec48.py::test_ca48_9_id_de_mensagem_estranho_vira_hash_ascii_curto
	@Test
	void ca11c_17_id_de_mensagem_estranho_vira_hash_ascii_curto() throws Exception {
		rodarComId("ação 😀 " + "x".repeat(200), "central_snapshot");
		String k = central.chaves().getFirst();
		assertThat(k).matches("\\p{ASCII}+").endsWith(":1");
		assertThat(k.length()).isLessThanOrEqualTo(100);
	}

	// --- CA48.10: garantia 4 e configuração ---

	// port: test_qa_spec48.py::test_ca48_10_recusa_de_conversa_nao_vaza_o_conteudo_nem_o_token
	@ParameterizedTest
	@MethodSource("todas")
	void ca11c_4_recusa_de_conversa_nao_vaza_o_conteudo_nem_o_token(String nome) {
		var e = recusaEm("5500000000012@s.whatsapp.net", nome, args48(nome));
		assertThat(e.getMessage()).doesNotContain(TOKEN).doesNotContain("32450");
	}

	// --- token nunca aparece ---

	// port: test_qa_spec48.py::test_token_no_sucesso_na_leitura_e_no_log_nunca_aparece
	@ParameterizedTest
	@MethodSource("todas")
	void ca11c_19_token_no_sucesso_na_leitura_e_no_log_nunca_aparece(String nome) throws Exception {
		responderJson(200, mapa("descricao", "ok " + TOKEN, "texto", "t " + TOKEN, "itens", List.of(mapa("id", 1, "texto", TOKEN)), "chave", TOKEN));
		String r = rodar(nome, args48(nome));
		assertThat(r).doesNotContain(TOKEN);
		assertThat(log.tudo()).doesNotContain(TOKEN);
		assertThat(logCompleto.tudo()).doesNotContain(TOKEN);
	}

	static Stream<Arguments> todasEFalhasDeRede() {
		return produto(Stream.concat(ESCRITAS.stream(), LEITURAS.stream()).toList(), List.of("connect", "read", "timeout", "5xx", "422"));
	}

	// port: test_qa_spec48.py::test_token_nos_erros_de_rede_e_de_status_nunca_aparece
	@ParameterizedTest
	@MethodSource("todasEFalhasDeRede")
	void ca11c_19_token_nos_erros_de_rede_e_de_status_nunca_aparece(String nome, String falha) {
		String eco = "eco " + TOKEN + " Bearer " + TOKEN;
		responderSempre(switch (falha) {
			case "connect" -> Resp.fechar();
			case "read" -> Resp.lixo();
			case "timeout" -> Resp.silencio();
			case "5xx" -> Resp.json(503, mapa("erro", "x", "mensagem", eco));
			default -> Resp.json(422, mapa("erro", "x", "mensagem", eco));
		});
		var e = recusa(nome, args48(nome));
		assertThat(e.getMessage()).doesNotContain(TOKEN);
		assertThat(log.tudo()).doesNotContain(TOKEN).doesNotContain("Bearer tok");
		assertThat(logCompleto.tudo()).doesNotContain(TOKEN).doesNotContain("Bearer tok");
	}

	// --- CA48.11: contrato ---

	private static JsonNode esquemaDoCorpo(JsonNode spec, String caminhoModelo, String metodo) {
		JsonNode op = spec.get("paths").get(caminhoModelo).get(metodo);
		String ref = op.get("requestBody").get("content").get("application/json").get("schema").get("$ref").asString();
		return spec.get("components").get("schemas").get(ref.substring(ref.lastIndexOf('/') + 1));
	}

	private static Set<String> nomes(JsonNode objeto) {
		var s = new LinkedHashSet<String>();
		objeto.propertyNames().forEach(s::add);
		return s;
	}

	// port: test_qa_spec48.py::test_ca48_11_cada_chamada_real_usa_so_caminho_metodo_e_campos_do_openapi
	@Test
	void ca11c_2_cada_chamada_real_usa_so_caminho_metodo_e_campos_do_openapi() throws Exception {
		JsonNode spec = CentralContratoTest.doc();
		record Chamada48(String nome, Map<String, Object> args, String modelo, String metodo) {
		}
		var chamadas = List.of(
				new Chamada48("central_movimentacao_lancar", entrada("tipo", "PROVENTO", "ativo", "X", "valor", "1", "subtipo", "JCP", "obs", "o", "data", HOJE),
						"/movimentacoes", "post"),
				new Chamada48("central_movimentacao_editar", entrada("id", 3, "ativo", "X", "data", HOJE, "quantidade", "1", "precoUnitario", "1", "valor", "1",
						"taxas", "1", "subtipo", "JCP", "obs", "o"), "/movimentacoes/{id}", "patch"),
				new Chamada48("central_movimentacao_editar", entrada("id", 3, "limpar", List.of("obs", "taxas")), "/movimentacoes/{id}", "patch"),
				new Chamada48("central_movimentacao_excluir", entrada("id", 3), "/movimentacoes/{id}", "delete"),
				new Chamada48("central_saldo_manual", entrada("ativo", "X", "valor", "1", "data", HOJE), "/saldos-manuais", "put"),
				new Chamada48("central_snapshot", entrada("data", HOJE, "atualizarCotacoes", false), "/snapshots", "post"));
		for (var c : chamadas) {
			rodar(c.nome(), c.args());
			var req = central.pedidos().getLast();
			assertThat(req.metodo().toLowerCase()).isEqualTo(c.metodo());
			assertThat(spec.get("paths").has(PREFIXO + c.modelo())).isTrue();
			assertThat(spec.get("paths").get(PREFIXO + c.modelo()).has(c.metodo())).isTrue();
			if (req.corpo().length > 0) {
				var props = nomes(esquemaDoCorpo(spec, PREFIXO + c.modelo(), c.metodo()).get("properties"));
				assertThat(nomes(corpo(req))).as(c.nome()).isSubsetOf(props);
			}
		}
		record Consulta(String nome, Map<String, Object> args, String caminho) {
		}
		var consultas = List.of(
				new Consulta("central_movimentacoes", entrada("ativo", "X", "desde", HOJE, "ate", HOJE, "tipo", "COMPRA", "limite", 5), "/movimentacoes"),
				new Consulta("central_simular_aporte", entrada("valor", "1"), "/carteira/simular-aporte"),
				new Consulta("central_independencia", entrada(), "/independencia"));
		for (var c : consultas) {
			rodar(c.nome(), c.args());
			var req = central.pedidos().getLast();
			var declarados = new LinkedHashSet<String>();
			spec.get("paths").get(PREFIXO + c.caminho()).get("get").path("parameters").forEach(p -> declarados.add(p.get("name").asString()));
			assertThat(req.params().keySet()).isSubsetOf(declarados);
		}
	}

	// port: test_qa_spec48.py::test_ca48_11_campos_obrigatorios_do_openapi_sempre_vao_no_corpo
	@Test
	void ca11c_2_campos_obrigatorios_do_openapi_sempre_vao_no_corpo() throws Exception {
		JsonNode spec = CentralContratoTest.doc();
		var obrigatorias = new LinkedHashMap<String, String[]>();
		obrigatorias.put("central_movimentacao_lancar", new String[] { "/movimentacoes", "post" });
		obrigatorias.put("central_saldo_manual", new String[] { "/saldos-manuais", "put" });
		obrigatorias.put("central_snapshot", new String[] { "/snapshots", "post" });
		for (var e : obrigatorias.entrySet()) {
			rodar(e.getKey(), args48(e.getKey()));
			var enviado = nomes(corpo(central.pedidos().getLast()));
			var exigidos = new LinkedHashSet<String>();
			esquemaDoCorpo(spec, PREFIXO + e.getValue()[0], e.getValue()[1]).path("required").forEach(n -> exigidos.add(n.asString()));
			assertThat(enviado).as(e.getKey()).containsAll(exigidos);
		}
	}

	// port: test_qa_spec48.py::test_ca48_11_catalogo_do_openapi_tem_ativos
	@Test
	void ca11c_2_catalogo_do_openapi_tem_ativos() throws Exception {
		JsonNode spec = CentralContratoTest.doc();
		String ref = spec.get("paths").get(PREFIXO + "/catalogo").get("get").get("responses").get("200").get("content").get("*/*").get("schema")
			.get("$ref").asString();
		JsonNode props = spec.get("components").get("schemas").get(ref.substring(ref.lastIndexOf('/') + 1)).get("properties");
		assertThat(props.has("ativos")).isTrue();
	}
}
