package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Spec 11c, CA11c.12 a CA11c.14 (investimentos: spec 48 do Python), porte de {@code test_spec48_investimentos_central.py} (81
 * funções): lançar, consultar, editar e excluir movimentação, saldo manual, snapshot, simulação de aporte e independência. O
 * relógio é sempre com fuso (2026-10-12T15:00:00Z, meio-dia em Brasília), e o corpo é conferido byte a byte (ordem do D9).
 * {@code test_ca48_9_mesmo_corpo_em_metodos_diferentes_tem_assinaturas_distintas} (que chama a gravação direto) está em
 * central/GravacaoComMetodoTest.
 */
@Timeout(300)
class CentralInvestimentosTest extends BaseDaCentral11c {

	static final List<String> ESCRITAS_48 = List.of("central_movimentacao_lancar", "central_movimentacao_editar",
			"central_movimentacao_excluir", "central_saldo_manual", "central_snapshot");
	static final List<String> LEITURAS_48 = List.of("central_movimentacoes", "central_simular_aporte", "central_independencia");
	static final List<String> NOVAS_48 = List.of("central_movimentacao_lancar", "central_movimentacoes", "central_movimentacao_editar",
			"central_movimentacao_excluir", "central_saldo_manual", "central_snapshot", "central_simular_aporte", "central_independencia");

	static Map<String, Object> args48(String nome) {
		return switch (nome) {
			case "central_movimentacoes" -> entrada("ativo", "BBAS3");
			case "central_snapshot", "central_independencia" -> entrada();
			default -> args(nome);
		};
	}

	static Arguments caso(String trecho, Object... pares) {
		return Arguments.of(entrada(pares), trecho);
	}

	static Stream<String> escritas() {
		return ESCRITAS_48.stream();
	}

	static Stream<String> novas() {
		return NOVAS_48.stream();
	}

	static Stream<String> leituras() {
		return LEITURAS_48.stream();
	}

	@BeforeEach
	void meioDiaEmBrasilia() {
		relogio.definir(Instant.parse("2026-10-12T15:00:00Z"));
	}

	// --- CA48.1: lançar movimentação ---

	// port: test_spec48_investimentos_central.py::test_ca48_1_compra_com_quantidade_e_preco_manda_chave_e_data_padrao
	@Test
	void ca11c_12_compra_com_quantidade_e_preco_manda_chave_e_data_padrao() throws Exception {
		responderEscrita("Compra de 10 BBAS3 a R$ 27,50 (R$ 275,00)");
		String r = rodarComId("WA1", "central_movimentacao_lancar", args("central_movimentacao_lancar"));
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo(MOVIMENTACOES);
		assertThat(p.chave()).isEqualTo("WA1:1");
		assertThat(p.texto()).isEqualTo(j("{'tipo':'COMPRA','ativo':'BBAS3','data':'" + HOJE + "','quantidade':'10','precoUnitario':'27.5'}"));
		assertThat(r).isEqualTo("Feito na Central: Compra de 10 BBAS3 a R$ 27,50 (R$ 275,00). Chave (para central_desfazer): WA1:1");
	}

	static Stream<Arguments> paresDeGrandezas() {
		return Stream.of(
				Arguments.of(entrada("quantidade", "0,0045", "valor", "R$ 500"), "'quantidade':'0.0045','valor':'500'"),
				Arguments.of(entrada("precoUnitario", 27.5, "valor", "2.300"), "'precoUnitario':'27.5','valor':'2300'"),
				Arguments.of(entrada("quantidade", 10, "precoUnitario", "27,50", "valor", "275,00", "taxas", "0,50"),
						"'quantidade':'10','precoUnitario':'27.5','taxas':'0.5','valor':'275'"));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_1_duas_das_tres_grandezas_bastam_e_ficam_canonicas
	@ParameterizedTest
	@MethodSource("paresDeGrandezas")
	void ca11c_12_duas_das_tres_grandezas_bastam_e_ficam_canonicas(Map<String, Object> campos, String esperado) throws Exception {
		var a = entrada("tipo", "venda", "ativo", " bitcoin ", "data", "2026-10-09");
		a.putAll(campos);
		rodar("central_movimentacao_lancar", a);
		assertThat(unicoPedido().texto()).isEqualTo(j("{'tipo':'VENDA','ativo':'BITCOIN','data':'2026-10-09'," + esperado + "}"));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_1_provento_aplicacao_e_resgate_levam_o_valor
	@Test
	void ca11c_12_provento_aplicacao_e_resgate_levam_o_valor() throws Exception {
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "BBAS3", "valor", "32,10", "subtipo", "dividendo", "obs", "a\nb");
		rodar("central_movimentacao_lancar", "tipo", "APLICACAO", "ativo", "CDB Inter", "valor", "1.000");
		rodar("central_movimentacao_lancar", "tipo", "RESGATE", "ativo", "CDB Inter", "valor", "500");
		assertThat(pedido(0).texto())
				.isEqualTo(j("{'tipo':'PROVENTO','ativo':'BBAS3','data':'" + HOJE + "','valor':'32.1','subtipo':'DIVIDENDO','obs':'a\\nb'}"));
		assertThat(corpo(pedido(1)).get("valor").asString()).isEqualTo("1000");
		assertThat(corpo(pedido(2)).get("tipo").asString()).isEqualTo("RESGATE");
	}

	static Stream<Arguments> lancarRecusas() {
		return Stream.of(caso("Tipo inválido"), caso("Tipo inválido", "tipo", "APORTE", "ativo", "X", "valor", "1"),
				caso("Tipo inválido", "tipo", "EVENTO", "ativo", "X", "valor", "1"),
				caso("Informe o ativo", "tipo", "COMPRA", "valor", "1", "quantidade", "1"),
				caso("Informe o ativo", "tipo", "COMPRA", "ativo", " ", "valor", "1", "quantidade", "1"),
				caso("no máximo 120", "tipo", "COMPRA", "ativo", "X".repeat(121), "valor", "1", "quantidade", "1"),
				caso("duas destas três", "tipo", "COMPRA", "ativo", "X"),
				caso("duas destas três", "tipo", "COMPRA", "ativo", "X", "quantidade", "10"),
				caso("duas destas três", "tipo", "VENDA", "ativo", "X", "valor", "100"),
				caso("duas destas três", "tipo", "VENDA", "ativo", "X", "quantidade", " ", "precoUnitario", null, "valor", ""),
				caso("precisa do valor", "tipo", "PROVENTO", "ativo", "X"),
				caso("mande só o valor", "tipo", "APLICACAO", "ativo", "X", "quantidade", "1", "valor", "1"),
				caso("mande só o valor", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "precoUnitario", "1"),
				caso("precisa do valor", "tipo", "RESGATE", "ativo", "X"),
				caso("só vale em PROVENTO", "tipo", "COMPRA", "ativo", "X", "quantidade", "1", "valor", "1", "subtipo", "JCP"),
				caso("no futuro", "tipo", "COMPRA", "ativo", "X", "quantidade", "1", "valor", "1", "data", "2026-10-13"),
				caso("Data inválida", "tipo", "COMPRA", "ativo", "X", "quantidade", "1", "valor", "1", "data", "ontem"),
				caso("inventado", "tipo", "COMPRA", "ativo", "X", "quantidade", "1", "valor", "1", "inventado", 1),
				caso("no máximo 1000", "tipo", "COMPRA", "ativo", "X", "quantidade", "1", "valor", "1", "obs", "x".repeat(1001)));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_1_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("lancarRecusas")
	void ca11c_12_lancar_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		recusaLocal("central_movimentacao_lancar", trecho, args);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_1_data_de_hoje_e_do_passado_passam
	@Test
	void ca11c_12_data_de_hoje_e_do_passado_passam() throws Exception {
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "data", HOJE);
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "data", "2020-01-31");
		assertThat(central.pedidos().stream().map(p -> corpo(p).get("data").asString()).toList()).containsExactly(HOJE, "2020-01-31");
	}

	// --- D2: grandezas sem adivinhar milhar, casas máximas ---

	static Stream<Arguments> camposEMilhares() {
		var l = new ArrayList<Arguments>();
		for (String campo : List.of("quantidade", "precoUnitario", "taxas")) {
			for (String valor : List.of("1.000", "2.300", "1,000")) {
				l.add(Arguments.of(campo, valor));
			}
		}
		return l.stream();
	}

	// port: test_spec48_investimentos_central.py::test_d2_milhar_ambiguo_e_recusado_em_quantidade_preco_e_taxas
	@ParameterizedTest
	@MethodSource("camposEMilhares")
	void ca11c_9_milhar_ambiguo_e_recusado_em_quantidade_preco_e_taxas(String campo, String valor) {
		var a = entrada("tipo", "COMPRA", "ativo", "BTC", "valor", "100");
		a.put(campo.equals("quantidade") ? "precoUnitario" : "quantidade", "1");
		a.put(campo, valor);
		var e = recusa("central_movimentacao_lancar", a);
		assertThat(e.getMessage()).contains("ambíguo");
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_d2_valor_em_reais_entende_milhar_como_na_46
	@Test
	void ca11c_9_valor_em_reais_entende_milhar_como_na_46() throws Exception {
		rodar("central_movimentacao_lancar", "tipo", "COMPRA", "ativo", "BTC", "quantidade", "1", "valor", "R$ 2.300");
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo("2300");
		assertThat(recusa("central_movimentacao_lancar", "tipo", "COMPRA", "ativo", "BTC", "quantidade", "1", "valor", "12.34.56").getMessage())
				.contains("ambíguo");
	}

	static Stream<Arguments> casasMaximas() {
		return Stream.of(Arguments.of("quantidade", "0,12345678", "0,123456789"), Arguments.of("precoUnitario", "27,123456", "27,1234567"),
				Arguments.of("taxas", "0,12", "0,123"));
	}

	// port: test_spec48_investimentos_central.py::test_d2_casas_maximas_conferidas_localmente
	@ParameterizedTest
	@MethodSource("casasMaximas")
	void ca11c_9_casas_maximas_conferidas_localmente(String campo, String ok, String longo) throws Exception {
		var base = entrada("tipo", "COMPRA", "ativo", "X", "valor", "100");
		base.put(campo.equals("quantidade") ? "precoUnitario" : "quantidade", "1");
		var certo = new LinkedHashMap<>(base);
		certo.put(campo, ok);
		rodar("central_movimentacao_lancar", certo);
		assertThat(central.pedidos()).hasSize(1);
		var errado = new LinkedHashMap<>(base);
		errado.put(campo, longo);
		assertThat(recusa("central_movimentacao_lancar", errado).getMessage()).contains("casas decimais");
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_spec48_investimentos_central.py::test_d2_valor_com_mais_de_duas_casas_e_recusado
	@Test
	void ca11c_9_valor_com_mais_de_duas_casas_e_recusado() throws Exception {
		assertThat(recusa("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "10,0051").getMessage()).contains("no máximo 2 casas");
		assertThat(recusa("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", 10.005).getMessage()).contains("no máximo 2 casas");
		rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "10,50");
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo("10.5");
	}

	static Stream<Arguments> zerosENegativos() {
		var l = new ArrayList<Arguments>();
		for (String campo : List.of("quantidade", "precoUnitario", "valor", "taxas")) {
			l.add(Arguments.of(campo, "0", "zero"));
			l.add(Arguments.of(campo, "0,00", "zero"));
			l.add(Arguments.of(campo, 0, "zero"));
			l.add(Arguments.of(campo, "-5", "negativo"));
			l.add(Arguments.of(campo, -1.5, "negativo"));
		}
		return l.stream();
	}

	// port: test_spec48_investimentos_central.py::test_d8_zero_e_negativo_tem_mensagem_propria
	@ParameterizedTest
	@MethodSource("zerosENegativos")
	void ca11c_9_zero_e_negativo_tem_mensagem_propria(String campo, Object valor, String palavra) {
		var a = entrada("tipo", "COMPRA", "ativo", "X", "quantidade", "1", "valor", "1");
		a.put(campo, valor);
		var e = recusa("central_movimentacao_lancar", a);
		if (campo.equals("taxas") && palavra.equals("zero")) {
			assertThat(e.getMessage()).contains("sem taxa: omita o campo (ou use limpar na edição)");
		}
		else {
			assertThat(e.getMessage()).contains("não pode ser " + palavra);
		}
		assertThat(e.getMessage()).doesNotContain("DESPESA").doesNotContain("RECEITA");
		semPedidos();
	}

	static Stream<Object> naoNumeros() {
		return Stream.of(true, List.of(1), Map.of("a", 1), "abc", "1e3");
	}

	// port: test_spec48_investimentos_central.py::test_d2_valor_que_nao_e_numero_e_recusado
	@ParameterizedTest
	@MethodSource("naoNumeros")
	void ca11c_9_valor_que_nao_e_numero_e_recusado(Object valor) {
		recusaLocal("central_movimentacao_lancar", entrada("tipo", "COMPRA", "ativo", "X", "quantidade", valor, "valor", "1"));
	}

	// --- CA48.2: consultar ---

	// port: test_spec48_investimentos_central.py::test_ca48_2_consulta_manda_os_filtros_validados_e_devolve_texto_e_dados
	@Test
	void ca11c_13_consulta_manda_os_filtros_validados_e_devolve_texto_e_dados() throws Exception {
		var itens = List.of(mapa("id", 31, "tipo", "COMPRA", "ativo", "BBAS3", "data", "2026-10-09", "editavel", true, "texto", "Compra"),
				mapa("id", 30, "tipo", "COMPRA", "ativo", "BBAS3", "data", "2026-09-09", "editavel", false, "motivo", "importada_b3"));
		responderJson(200, mapa("texto", "2 movimentações", "itens", itens, "total", 2));
		String saida = rodar("central_movimentacoes", "ativo", " BBAS3 ", "desde", "2026-01-01", "ate", "2026-10-12", "tipo", "compra", "limite", "20");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo(MOVIMENTACOES);
		assertThat(p.query()).isEqualTo("ativo=BBAS3&desde=2026-01-01&ate=2026-10-12&tipo=COMPRA&limite=20");
		assertThat(p.temHeader("idempotency-key")).isFalse();
		assertThat(saida).startsWith("2 movimentações\n\nDados: ");
		JsonNode dados = ServidorLoopback.JSON.readTree(saida.split("Dados: ", 2)[1]);
		assertThat(dados.get("itens").get(0).get("id").asInt()).isEqualTo(31);
		assertThat(dados.get("itens").get(1).get("editavel").asBoolean(true)).isFalse();
		assertThat(dados.get("itens").get(1).get("motivo").asString()).isEqualTo("importada_b3");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_2_sem_filtros_nao_manda_query
	@Test
	void ca11c_13_sem_filtros_nao_manda_query() throws Exception {
		rodar("central_movimentacoes", "ativo", " ", "desde", null, "limite", "");
		assertThat(unicoPedido().query()).isEmpty();
	}

	static Stream<Arguments> filtrosInvalidos() {
		return Stream.of(caso("Data inválida", "desde", "01/01/2026"), caso("Data inválida", "ate", "2026-02-30"),
				caso("Tipo inválido", "tipo", "DESPESA"), caso("Tipo inválido", "tipo", "x"), caso("Limite inválido", "limite", 0),
				caso("Limite inválido", "limite", 201), caso("Limite inválido", "limite", "dez"), caso("Limite inválido", "limite", true),
				caso("numa linha", "ativo", "a\nb"), caso("no máximo 120", "ativo", "x".repeat(121)));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_2_filtro_invalido_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("filtrosInvalidos")
	void ca11c_13_filtro_invalido_nao_chama_a_central(Map<String, Object> args, String trecho) {
		var e = recusa("central_movimentacoes", args);
		assertThat(e.getMessage()).contains(trecho);
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_2_consulta_aceita_os_tipos_que_so_se_fazem_na_tela
	@ParameterizedTest
	@ValueSource(strings = {"APORTE", "RETIRADA", "EVENTO", "RESGATE"})
	void ca11c_13_consulta_aceita_os_tipos_que_so_se_fazem_na_tela(String tipo) throws Exception {
		rodar("central_movimentacoes", "tipo", tipo);
		assertThat(unicoPedido().params().get("tipo")).isEqualTo(tipo);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_2_lista_longa_corta_por_item_sem_truncar_id
	@Test
	void ca11c_15_lista_longa_de_movimentacoes_corta_por_item_sem_truncar_id() throws Exception {
		var itens = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < 300; i++) {
			itens.add(mapa("id", 1000 + i, "tipo", "COMPRA", "ativo", "BBAS3", "texto", "Compra " + i, "editavel", true));
		}
		responderJson(200, mapa("texto", "T", "itens", itens, "total", 300));
		String saida = rodar("central_movimentacoes", "limite", 50);
		String resto = saida.split("\n\nDados: ", 2)[1];
		int corte = resto.lastIndexOf(" (");
		JsonNode d = ServidorLoopback.JSON.readTree(resto.substring(0, corte));
		int n = d.get("itens").size();
		assertThat(n).isBetween(1, 299);
		for (int i = 0; i < n; i++) {
			assertThat(d.get("itens").get(i).get("id").asInt()).isEqualTo(1000 + i);
			assertThat(d.get("itens").get(i).get("texto").asString()).isEqualTo("Compra " + i);
		}
		assertThat(resto.substring(corte + 2)).isEqualTo((300 - n) + " itens não mostrados: refine a busca)");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_2_404_de_central_antiga_e_aviso_sem_excecao
	@Test
	void ca11c_13_404_de_central_antiga_e_aviso_sem_excecao() throws Exception {
		responderJson(404, mapa());
		assertThat(rodar("central_movimentacoes")).contains("ainda não está disponível");
	}

	// --- CA48.3: editar ---

	// port: test_spec48_investimentos_central.py::test_ca48_3_editar_manda_so_o_informado_com_patch_e_chave
	@Test
	void ca11c_13_editar_manda_so_o_informado_com_patch_e_chave() throws Exception {
		responderEscrita("BBAS3 09/10: preço R$ 27,50 → R$ 27,80");
		String r = rodarComId("WA3", "central_movimentacao_editar", "id", 31, "precoUnitario", "27,80");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("PATCH");
		assertThat(p.caminho()).isEqualTo(MOVIMENTACAO);
		assertThat(p.chave()).isEqualTo("WA3:1");
		assertThat(p.texto()).isEqualTo(j("{'precoUnitario':'27.8'}"));
		assertThat(r).isEqualTo("Feito na Central: BBAS3 09/10: preço R$ 27,50 → R$ 27,80. Chave (para central_desfazer): WA3:1");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_3_todos_os_campos_validados
	@Test
	void ca11c_13_editar_todos_os_campos_validados() throws Exception {
		rodar("central_movimentacao_editar", "id", " 31 ", "ativo", " ITSA4 ", "data", "2026-10-08", "quantidade", "12", "precoUnitario", "27,80",
				"valor", "R$ 1.234,56", "taxas", "1,5", "subtipo", "jcp", "obs", "linha 1\nlinha 2");
		var p = unicoPedido();
		assertThat(p.texto()).isEqualTo(j("{'ativo':'ITSA4','data':'2026-10-08','quantidade':'12','precoUnitario':'27.8','taxas':'1.5',"
				+ "'valor':'1234.56','subtipo':'JCP','obs':'linha 1\\nlinha 2'}"));
		assertThat(p.caminho()).isEqualTo(MOVIMENTACAO);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_3_limpar_vira_null_explicito_so_para_obs_e_taxas
	@Test
	void ca11c_13_limpar_vira_null_explicito_so_para_obs_e_taxas() throws Exception {
		rodar("central_movimentacao_editar", "id", 31, "limpar", List.of("obs", "taxas", "obs"));
		assertThat(pedido(0).texto()).isEqualTo(j("{'obs':null,'taxas':null}"));
		rodar("central_movimentacao_editar", "id", 31, "limpar", "taxas", "valor", "100");
		assertThat(pedido(1).texto()).isEqualTo(j("{'valor':'100','taxas':null}"));
	}

	static Stream<Arguments> editarRecusas() {
		return Stream.of(caso("Id da movimentação inválido", "precoUnitario", "27"),
				caso("Id da movimentação inválido", "id", 0, "valor", "1"), caso("Id da movimentação inválido", "id", "31/../x", "valor", "1"),
				caso("Id da movimentação inválido", "id", true, "valor", "1"), caso("Id da movimentação inválido", "id", 2.5, "valor", "1"),
				caso("Nada a alterar", "id", 31), caso("Nada a alterar", "id", 31, "limpar", List.of()),
				caso("Nada a alterar", "id", 31, "valor", " "), caso("mande-os sem o tipo", "id", 31, "tipo", "VENDA"),
				caso("O tipo não muda", "id", 31, "tipo", "COMPRA", "valor", "1"),
				caso("só obs, taxas", "id", 31, "limpar", List.of("valor")), caso("só obs, taxas", "id", 31, "limpar", List.of("subtipo")),
				caso("limpar inválido", "id", 31, "limpar", List.of(1)),
				caso("em limpar e também com valor", "id", 31, "obs", "x", "limpar", List.of("obs")),
				caso("em limpar e também com valor", "id", 31, "taxas", "1", "limpar", List.of("taxas")),
				caso("ambíguo", "id", 31, "quantidade", "1.000"), caso("não pode ser zero", "id", 31, "precoUnitario", "0"),
				caso("não pode ser negativo", "id", 31, "taxas", "-1"), caso("casas decimais", "id", 31, "quantidade", "0,123456789"),
				caso("no futuro", "id", 31, "data", "2026-10-13"), caso("Data inválida", "id", 31, "data", "x"),
				caso("no máximo 120", "id", 31, "ativo", "x".repeat(121)), caso("inventado", "id", 31, "valor", "1", "inventado", 1));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_3_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("editarRecusas")
	void ca11c_13_editar_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		recusaLocal("central_movimentacao_editar", trecho, args);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_3_nada_mudou_e_repassado_como_veio
	@Test
	void ca11c_13_nada_mudou_e_repassado_como_veio() throws Exception {
		responderJson(200, mapa("descricao", "Nada mudou: a movimentação já era assim."));
		assertThat(rodar("central_movimentacao_editar", "id", 31, "valor", "275")).isEqualTo("Nada mudou: a movimentação já era assim.");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_3_tipo_invalido_da_central_devolve_a_mensagem
	@Test
	void ca11c_13_tipo_invalido_da_central_devolve_a_mensagem() {
		responderJson(422, mapa("erro", "tipo_invalido", "mensagem", "O tipo não se troca."));
		assertThat(recusa("central_movimentacao_editar", "id", 31, "valor", "1").getMessage()).isEqualTo("O tipo não se troca.");
	}

	// --- CA48.4: excluir ---

	// port: test_spec48_investimentos_central.py::test_ca48_4_excluir_manda_delete_sem_corpo_com_chave
	@Test
	void ca11c_13_excluir_manda_delete_sem_corpo_com_chave() throws Exception {
		responderEscrita("Excluída: Compra de 10 BBAS3");
		String r = rodarComId("WA4", "central_movimentacao_excluir", "id", 31);
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("DELETE");
		assertThat(p.caminho()).isEqualTo(MOVIMENTACAO);
		assertThat(p.chave()).isEqualTo("WA4:1");
		assertThat(p.corpo()).isEmpty();
		assertThat(p.temHeader("content-type")).isFalse();
		assertThat(p.temHeader("content-length")).isFalse();
		assertThat(r).isEqualTo("Feito na Central: Excluída: Compra de 10 BBAS3. Chave (para central_desfazer): WA4:1");
	}

	static Stream<Object> idsInvalidos() {
		return Stream.of(null, 0, -1, "abc", "1; DROP", "../9", java.math.BigInteger.TWO.pow(63), 3.5, true);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_4_id_invalido_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("idsInvalidos")
	void ca11c_13_excluir_id_invalido_nao_chama_a_central(Object id) {
		assertThat(recusa("central_movimentacao_excluir", "id", id).getMessage()).contains("Id da movimentação inválido");
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_4_importada_da_b3_devolve_a_mensagem
	@Test
	void ca11c_13_importada_da_b3_devolve_a_mensagem() {
		responderJson(422, mapa("erro", "importada_b3", "mensagem", "Veio da B3."));
		assertThat(recusa("central_movimentacao_excluir", "id", 31).getMessage()).isEqualTo("Veio da B3.");
	}

	// --- CA48.5: saldo manual ---

	// port: test_spec48_investimentos_central.py::test_ca48_5_saldo_manda_put_com_data_padrao_e_chave
	@Test
	void ca11c_14_saldo_manda_put_com_data_padrao_e_chave() throws Exception {
		responderEscrita("CDB Inter: saldo R$ 32.450,00 em 12/10");
		String r = rodarComId("WA5", "central_saldo_manual", args("central_saldo_manual"));
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("PUT");
		assertThat(p.caminho()).isEqualTo(SALDOS);
		assertThat(p.chave()).isEqualTo("WA5:1");
		assertThat(p.header("content-type")).isEqualTo("application/json");
		assertThat(p.texto()).isEqualTo(j("{'ativo':'CDB Inter','valor':'32450','data':'" + HOJE + "'}"));
		assertThat(r).isEqualTo("Feito na Central: CDB Inter: saldo R$ 32.450,00 em 12/10. Chave (para central_desfazer): WA5:1");
	}

	static Stream<Object> zeros() {
		return Stream.of("0", 0, 0.0, "0,00", "0.00", " 0 ", "R$ 0", "000");
	}

	// port: test_spec48_investimentos_central.py::test_d6_saldo_aceita_zero_como_resgate_total
	@ParameterizedTest
	@MethodSource("zeros")
	void ca11c_14_saldo_aceita_zero_como_resgate_total(Object zero) throws Exception {
		rodar("central_saldo_manual", "ativo", "CDB", "valor", zero, "data", "2026-10-01");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'ativo':'CDB','valor':'0','data':'2026-10-01'}"));
	}

	static Stream<Arguments> saldoRecusas() {
		return Stream.of(caso("Informe o ativo", "valor", "1"), caso("Informe o saldo", "ativo", "CDB"),
				caso("Informe o saldo", "ativo", "CDB", "valor", " "), caso("Informe o saldo", "ativo", "CDB", "valor", null),
				caso("não pode ser negativo", "ativo", "CDB", "valor", "-1"), caso("não pode ser negativo", "ativo", "CDB", "valor", -0.5),
				caso("não pode ser negativo", "ativo", "CDB", "valor", "-0"), caso("ambíguo", "ativo", "CDB", "valor", "1,234"),
				caso("no máximo 2 casas", "ativo", "CDB", "valor", "10,0051"), caso("não é um número", "ativo", "CDB", "valor", "abc"),
				caso("Valor numérico inválido", "ativo", "CDB", "valor", true),
				caso("no futuro", "ativo", "CDB", "valor", "1", "data", "2026-10-13"), caso("Data inválida", "ativo", "CDB", "valor", "1", "data", "x"),
				caso("no máximo 120", "ativo", "x".repeat(121), "valor", "1"), caso("inventado", "ativo", "CDB", "valor", "1", "inventado", 1));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_5_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("saldoRecusas")
	void ca11c_14_saldo_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		recusaLocal("central_saldo_manual", trecho, args);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_5_mes_fechado_rn45_devolve_a_mensagem_e_o_codigo
	@Test
	void ca11c_14_saldo_mes_fechado_rn45_devolve_a_mensagem_e_o_codigo() {
		responderJson(422, mapa("erro", "regra_negocio", "codigo", "RN-45", "mensagem", "Mês fechado."));
		assertThat(recusa("central_saldo_manual", args("central_saldo_manual")).getMessage()).isEqualTo("Mês fechado. (código: RN-45)");
	}

	// --- CA48.6: snapshot ---

	// port: test_spec48_investimentos_central.py::test_ca48_6_snapshot_manda_data_e_atualizar_cotacoes_preenchidos
	@Test
	void ca11c_14_snapshot_manda_data_e_atualizar_cotacoes_preenchidos() throws Exception {
		responderEscrita("Snapshot de 12/10: R$ 120.000,00");
		String r = rodarComId("WA6", "central_snapshot");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo(SNAPSHOTS);
		assertThat(p.chave()).isEqualTo("WA6:1");
		assertThat(p.texto()).isEqualTo(j("{'data':'" + HOJE + "','atualizarCotacoes':true}"));
		assertThat(r).isEqualTo("Feito na Central: Snapshot de 12/10: R$ 120.000,00. Chave (para central_desfazer): WA6:1");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_6_data_e_atualizar_informados
	@Test
	void ca11c_14_snapshot_data_e_atualizar_informados() throws Exception {
		rodar("central_snapshot", "data", "2026-09-30", "atualizarCotacoes", false);
		assertThat(unicoPedido().texto()).isEqualTo(j("{'data':'2026-09-30','atualizarCotacoes':false}"));
	}

	static Stream<Arguments> snapshotRecusas() {
		return Stream.of(caso("no futuro", "data", "2026-10-13"), caso("Data inválida", "data", "mês"),
				caso("atualizarCotacoes inválido", "atualizarCotacoes", "não"), caso("atualizarCotacoes inválido", "atualizarCotacoes", 0),
				caso("inventado", "inventado", 1));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_6_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("snapshotRecusas")
	void ca11c_14_snapshot_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		var e = recusa("central_snapshot", args);
		assertThat(e.getMessage()).contains(trecho);
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_6_mes_fechado_rn59_devolve_a_mensagem_e_o_codigo
	@Test
	void ca11c_14_snapshot_mes_fechado_rn59_devolve_a_mensagem_e_o_codigo() {
		responderJson(422, mapa("erro", "regra_negocio", "codigo", "RN-59", "mensagem", "Mês fechado para snapshot."));
		assertThat(recusa("central_snapshot").getMessage()).isEqualTo("Mês fechado para snapshot. (código: RN-59)");
	}

	// --- CA48.7: simular aporte e independência ---

	// port: test_spec48_investimentos_central.py::test_ca48_7_simular_manda_o_valor_validado_e_devolve_o_texto
	@Test
	void ca11c_14_simular_manda_o_valor_validado_e_devolve_o_texto() throws Exception {
		responderJson(200, mapa("texto", "Coloque R$ 1.500 em ações", "valor", 3000.0, "linhas", List.of(mapa("classe", "ACOES", "aporte", 1500.0))));
		String saida = rodar("central_simular_aporte", "valor", "3.000");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo(PREFIXO + "/carteira/simular-aporte");
		assertThat(p.query()).isEqualTo("valor=3000");
		assertThat(p.temHeader("idempotency-key")).isFalse();
		assertThat(saida).startsWith("Coloque R$ 1.500 em ações\n\nDados: ").contains("\"classe\":\"ACOES\"");
	}

	static Stream<Arguments> valoresDoAporte() {
		return Stream.of(Arguments.of("10000", "10000"), Arguments.of("1.234,56", "1234.56"), Arguments.of(3000, "3000"),
				Arguments.of("R$ 3 000", "3000"));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_7_valor_do_aporte_pelo_valor_da_conta
	@ParameterizedTest
	@MethodSource("valoresDoAporte")
	void ca11c_14_valor_do_aporte_pelo_valor_da_conta(Object valor, String esperado) throws Exception {
		rodar("central_simular_aporte", "valor", valor);
		assertThat(unicoPedido().params().get("valor")).isEqualTo(esperado);
	}

	static Stream<Arguments> aportesInvalidos() {
		return Stream.of(Arguments.of(null, "Informe o valor"), Arguments.of(" ", "Informe o valor"), Arguments.of("0", "maior que zero"),
				Arguments.of("-5", "maior que zero"), Arguments.of("1,234", "ambíguo"), Arguments.of("abc", "não é um número"),
				Arguments.of(true, "inválido"));
	}

	// port: test_spec48_investimentos_central.py::test_ca48_7_valor_invalido_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("aportesInvalidos")
	void ca11c_14_aporte_com_valor_invalido_nao_chama_a_central(Object valor, String trecho) {
		var e = recusa("central_simular_aporte", "valor", valor);
		assertThat(e.getMessage()).contains(trecho);
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_7_independencia_e_get_sem_parametro_com_o_texto
	@Test
	void ca11c_14_independencia_e_get_sem_parametro_com_o_texto() throws Exception {
		responderJson(200, mapa("texto", "Faltam R$ 800.000 para a aposentadoria", "custoVidaMensal", 6000.0, "avisos", List.of()));
		String saida = rodar("central_independencia");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo(PREFIXO + "/independencia");
		assertThat(p.query()).isEmpty();
		assertThat(p.corpo()).isEmpty();
		assertThat(saida).startsWith("Faltam R$ 800.000 para a aposentadoria\n\nDados: ");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_7_nenhuma_das_duas_grava
	@Test
	void ca11c_14_nenhuma_das_duas_grava() throws Exception {
		rodar("central_simular_aporte", "valor", "100");
		rodar("central_independencia");
		assertThat(central.pedidos()).allMatch(p -> p.metodo().equals("GET") && !p.temHeader("idempotency-key"));
	}

	// --- CA48.8: erros ---

	// port: test_spec48_investimentos_central.py::test_ca48_8_ativo_desconhecido_devolve_sugestoes_e_manda_perguntar
	@Test
	void ca11c_7_ativo_desconhecido_devolve_sugestoes_e_manda_perguntar() {
		responderJson(422, mapa("erro", "ativo_desconhecido", "mensagem", "Não achei o ativo 'bbas'.", "sugestoes", List.of("BBAS3", "BBDC4")));
		for (String nome : ESCRITAS_48) {
			var e = recusa(nome, args48(nome));
			assertThat(e.getMessage()).as(nome).isEqualTo("Não achei o ativo 'bbas'. Sugestões da Central: BBAS3, BBDC4. "
					+ "Pergunte ao usuário qual usar; não escolha sozinho.");
			assertThat(ehIncerto(e)).isFalse();
		}
	}

	// port: test_spec48_investimentos_central.py::test_ca48_8_ativo_desconhecido_sem_sugestoes_diz_nenhuma
	@Test
	void ca11c_7_ativo_desconhecido_sem_sugestoes_diz_nenhuma() {
		responderJson(422, mapa("erro", "ativo_desconhecido", "mensagem", "Sem ativo."));
		assertThat(recusa("central_saldo_manual", args("central_saldo_manual")).getMessage()).contains("Sugestões da Central: nenhuma");
	}

	record Erro422(String erro, String codigo, String mensagem) {
	}

	static Stream<Arguments> erros422() {
		var erros = List.of(new Erro422("tipo_incompativel", null, "COMPRA só vale em ativo de cotação."),
				new Erro422("tipo_invalido", null, "O tipo não se troca."), new Erro422("regra_negocio", "RN-52", "Venda acima do disponível."),
				new Erro422("regra_negocio", "RN-48", "Aporte do Fluxo se muda na tela."), new Erro422("importada_b3", null, "Veio da B3."),
				new Erro422("valor_invalido", null, "Milhar ambíguo sem vírgula."), new Erro422("regra_negocio", "RN-45", "Mês fechado."),
				new Erro422("regra_negocio", "RN-59", "Mês fechado para snapshot."));
		var l = new ArrayList<Arguments>();
		for (String nome : ESCRITAS_48) {
			for (Erro422 e : erros) {
				l.add(Arguments.of(nome, e));
			}
		}
		return l.stream();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_8_erros_da_central_devolvem_a_mensagem
	@ParameterizedTest
	@MethodSource("erros422")
	void ca11c_7_erros_da_central_devolvem_a_mensagem(String nome, Erro422 e) {
		var corpoErro = mapa("erro", e.erro(), "mensagem", e.mensagem());
		if (e.codigo() != null) {
			corpoErro.put("codigo", e.codigo());
		}
		responderJson(422, corpoErro);
		var ex = recusa(nome, args48(nome));
		assertThat(ehIncerto(ex)).isFalse();
		assertThat(ex.getMessage()).isEqualTo(e.codigo() == null ? e.mensagem() : e.mensagem() + " (código: " + e.codigo() + ")");
	}

	static Stream<Arguments> incertos() {
		var l = new ArrayList<Arguments>();
		for (String nome : ESCRITAS_48) {
			for (String falha : List.of("timeout", "5xx", "ilegivel", "queda")) {
				l.add(Arguments.of(nome, falha));
			}
		}
		return l.stream();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_8_incerto_avisa_para_nao_repetir
	@ParameterizedTest
	@MethodSource("incertos")
	void ca11c_18_incerto_avisa_para_nao_repetir(String nome, String falha) {
		responderSempre(CentralContasTest.falha(falha));
		var e = recusa(nome, args48(nome));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).contains("pode ter sido gravado").contains("não repita sem conferir");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_8_leituras_com_timeout_e_5xx_nao_dizem_gravado
	@ParameterizedTest
	@MethodSource("leituras")
	void ca11c_18_leituras_com_timeout_e_5xx_nao_dizem_gravado(String nome) {
		responderJson(503, mapa("mensagem", "fora"));
		var e = recusa(nome, args48(nome));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(e.getMessage()).doesNotContain("gravado");
		responderSempre(Resp.silencio());
		assertThat(recusa(nome, args48(nome)).getMessage()).contains("não respondeu");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_8_pelo_loop_o_erro_vira_tool_result_sem_excecao
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_18_pelo_laco_o_erro_vira_tool_result_sem_excecao(String nome) {
		responderJson(422, mapa("erro", "importada_b3", "mensagem", "Recusado."));
		var res = rodarPelaConversa(DONO, mid("L48"), chamada(nome, args48(nome)));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).contains("Recusado.");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_8_token_nunca_aparece_no_erro
	@Test
	void ca11c_19_token_nunca_aparece_no_erro() {
		responderJson(422, mapa("erro", "x", "mensagem", "eco " + TOKEN));
		var e = recusa("central_saldo_manual", args("central_saldo_manual"));
		assertThat(e.getMessage()).doesNotContain(TOKEN).contains("[token]");
	}

	// --- CA48.9: idempotência ---

	// port: test_spec48_investimentos_central.py::test_ca48_9_replay_diz_que_ja_estava_feito
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_8_replay_diz_que_ja_estava_feito(String nome) throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "Feito antes", "chave", "K:1")).com("Idempotent-Replay", "true"));
		assertThat(rodar(nome, args48(nome))).isEqualTo("Já estava feito na Central (repetição desta mesma mensagem): Feito antes. Chave: K:1. Não repita.");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_9_chave_reutilizada_diz_que_ja_estava_feito
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_8_chave_reutilizada_diz_que_ja_estava_feito(String nome) throws Exception {
		responderJson(409, mapa("erro", "chave_reutilizada", "mensagem", "x", "original", mapa("descricao", "O original", "chave", "M48:1")));
		assertThat(rodar(nome, args48(nome)))
				.isEqualTo("Já estava feito na Central (esta mensagem já tinha sido processada): O original. Chave: M48:1. Não repita.");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_9_retentativa_identica_apos_timeout_reusa_a_chave
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_17_retentativa_identica_apos_timeout_reusa_a_chave(String nome) {
		timeoutNaPrimeira("ok");
		String m = mid("MTO48");
		var c = chamada(nome, args48(nome));
		rodarPelaConversa(DONO, m, c, c);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_spec48_investimentos_central.py::test_ca48_9_retentativa_com_padroes_equivalentes_reusa_a_chave
	@Test
	void ca11c_17_retentativa_com_padroes_equivalentes_reusa_a_chave() {
		var n = new AtomicInteger();
		central.regra(p -> {
			int i = n.incrementAndGet();
			return i == 1 || i == 3 || i == 5 ? Resp.silencio() : escrita(p, "ok");
		});
		String m = mid("MEQ48");
		var saidas = emTurno(m, () -> exec("central_snapshot", entrada()),
				() -> exec("central_snapshot", entrada("data", HOJE, "atualizarCotacoes", true)),
				() -> exec("central_saldo_manual", entrada("ativo", "CDB", "valor", "1.000")),
				() -> exec("central_saldo_manual", entrada("ativo", "CDB", "valor", "1000", "data", HOJE)),
				() -> exec("central_movimentacao_lancar", entrada("tipo", "compra", "ativo", "BTC", "quantidade", "0,5", "valor", "R$ 500")),
				() -> exec("central_movimentacao_lancar", entrada("tipo", "COMPRA", "ativo", "BTC", "quantidade", 0.5, "valor", "500,00", "data", HOJE)));
		for (int i : List.of(0, 2, 4)) {
			assertThat(ehIncerto((Exception) saidas.get(i))).as("saida " + i).isTrue();
		}
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1", m + ":2", m + ":2", m + ":3", m + ":3");
		for (int a : List.of(0, 2, 4)) {
			assertThat(pedido(a).texto()).isEqualTo(pedido(a + 1).texto());
		}
	}

	// port: test_spec48_investimentos_central.py::test_ca48_9_retentativa_depois_da_meia_noite_mantem_data_e_chave
	@Test
	void ca11c_6_retentativa_depois_da_meia_noite_mantem_data_e_chave() {
		relogio.definir(Instant.parse("2026-11-01T02:59:59Z")); // 23:59:59 de 31/10 em Brasília
		central.regra(p -> p.ordem() <= 3 ? Resp.silencio() : escrita(p, "ok"));
		String m = mid("MMN48");
		var saidas = emTurno(m, () -> exec("central_saldo_manual", entrada("ativo", "CDB", "valor", "10")),
				() -> exec("central_snapshot", entrada()),
				() -> exec("central_movimentacao_lancar", entrada("tipo", "PROVENTO", "ativo", "X", "valor", "1")), () -> {
					relogio.definir(Instant.parse("2026-11-01T03:00:01Z")); // 00:00:01 de 01/11 em Brasília
					return exec("central_saldo_manual", entrada("ativo", "CDB", "valor", "10"));
				}, () -> exec("central_snapshot", entrada()),
				() -> exec("central_movimentacao_lancar", entrada("tipo", "PROVENTO", "ativo", "X", "valor", "1")));
		for (int i = 0; i < 3; i++) {
			assertThat(ehIncerto((Exception) saidas.get(i))).as("saida " + i).isTrue();
		}
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2", m + ":3", m + ":1", m + ":2", m + ":3");
		for (int a = 0; a < 3; a++) {
			assertThat(pedido(a).texto()).isEqualTo(pedido(a + 3).texto());
			assertThat(corpo(pedido(a + 3)).get("data").asString()).isEqualTo("2026-10-31");
		}
	}

	// port: test_spec48_investimentos_central.py::test_ca48_9_put_patch_e_delete_nao_dividem_chave
	@Test
	void ca11c_5_put_patch_e_delete_nao_dividem_chave() {
		central.regra(p -> p.ordem() <= 3 ? Resp.silencio() : escrita(p, "ok"));
		var passos = new ArrayList<Passo>();
		for (int i = 0; i < 2; i++) {
			passos.add(() -> exec("central_movimentacao_editar", entrada("id", 31, "valor", "10")));
			passos.add(() -> exec("central_movimentacao_excluir", entrada("id", 31)));
			passos.add(() -> exec("central_saldo_manual", entrada("ativo", "CDB", "valor", "10")));
		}
		emTurno(mid("MPD48"), passos.toArray(new Passo[0]));
		assertThat(central.pedidos().stream().map(p -> p.metodo()).toList()).containsExactly("PATCH", "DELETE", "PUT", "PATCH", "DELETE", "PUT");
		var k = central.chaves();
		assertThat(k.subList(0, 3).stream().distinct().count()).isEqualTo(3);
		assertThat(k.subList(0, 3)).isEqualTo(k.subList(3, 6));
	}

	// --- CA48.10: garantia 4 ---

	// port: test_spec48_investimentos_central.py::test_ca48_10_dono_no_principal_recebe_as_oito
	@Test
	void ca11c_3_dono_no_principal_recebe_as_oito() {
		rodarPelaConversa(DONO, mid("O48"), chamada("central_independencia", entrada()));
		assertThat(oferecidas()).containsAll(NOVAS_48);
	}

	// port: test_spec48_investimentos_central.py::test_ca48_10_outras_conversas_nao_recebem_e_o_loop_recusa
	@ParameterizedTest
	@ValueSource(strings = {OUTRO, GRUPO_CENTRAL})
	void ca11c_3_outras_conversas_nao_recebem_e_o_laco_recusa(String jid) {
		var res = rodarPelaConversa(jid, mid("R48"), chamada("central_movimentacao_excluir", args("central_movimentacao_excluir")));
		assertThat(oferecidas()).doesNotContainAnyElementsOf(NOVAS_48);
		assertThat(recusadaSemOferecer(res.getFirst())).isTrue();
		semPedidos();
	}

	static Stream<Arguments> nomesEJids() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS_48) {
			for (String jid : List.of(OUTRO, GRUPO_CENTRAL, "")) {
				l.add(Arguments.of(nome, jid));
			}
		}
		return l.stream();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_10_executor_recusa_com_conferir_antes_de_validar
	@ParameterizedTest
	@MethodSource("nomesEJids")
	void ca11c_4_executor_recusa_com_conferir_antes_de_validar(String nome, String jid) {
		assertThat(recusaEm(jid, nome, args48(nome)).getMessage()).contains("conversa do dono");
		assertThat(recusaEm(jid, nome, entrada()).getMessage()).contains("conversa do dono");
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_10_dono_por_outro_numero_do_bot_recusa
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_4_dono_por_outro_numero_do_bot_recusa(String nome) {
		var c2 = convNoNumero(numeroBeta(), DONO);
		assertThat(falha(nome, c2, args48(nome)).getMessage()).contains("conversa do dono");
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_ca48_10_sem_o_grupo_central_nao_ha_as_oito
	@Test
	void ca11c_3_sem_o_grupo_central_nao_ha_as_oito() {
		assertThat(oferecidasSemCentral()).doesNotContainAnyElementsOf(NOVAS_48);
	}

	// --- D1, D3, D4, D8, D9: ferramentas, descrições e schemas ---

	// port: test_spec48_investimentos_central.py::test_d1_as_oito_estao_registradas_nos_dois_lados
	@Test
	void ca11c_3_as_oito_estao_registradas_nos_dois_lados() {
		var nomes = centralDoCerebro.ferramentas().stream().map(f -> f.get("name").asString()).toList();
		assertThat(nomes).containsAll(NOVAS_48);
		assertThat(centralDoCerebro.executores().keySet()).containsAll(NOVAS_48);
	}

	// port: test_spec48_investimentos_central.py::test_d1_catalogo_cita_ativos_e_lista_os_que_a_central_devolve
	@Test
	void ca11c_16_catalogo_cita_ativos_e_lista_os_que_a_central_devolve() throws Exception {
		assertThat(ferramenta("central_catalogo").get("description").asString()).contains("ativos");
		responderJson(200, mapa("categorias", List.of(), "ativos",
				List.of(mapa("codigo", "BBAS3", "nome", "Banco do Brasil", "classe", "ACOES", "precificacao", "COTACAO"),
						mapa("codigo", "CDB-INTER", "classe", "CDB", "precificacao", "MANUAL"), mapa("nome", "sem código"), "lixo")));
		String saida = rodar("central_catalogo");
		assertThat(saida).contains("BBAS3 (Banco do Brasil), ACOES, COTACAO").contains("CDB-INTER, CDB, MANUAL").doesNotContain("sem código");
		assertThat(saida).contains("Ativos da carteira (código, nome, classe, precificação): BBAS3 (Banco do Brasil), ACOES, COTACAO; CDB-INTER, CDB, MANUAL");
	}

	// port: test_spec48_investimentos_central.py::test_d8_aviso_de_gravar_bate_com_o_resultado
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11c_16_aviso_de_gravar_bate_com_o_resultado(String nome) {
		String d = ferramenta(nome).get("description").asString();
		assertThat(d).contains("já estava feito, não repita").doesNotContain("já estava lançado");
	}

	static Stream<Arguments> camposDeValor() {
		return Stream.of(Arguments.of("central_movimentacao_lancar", "valor"), Arguments.of("central_movimentacao_lancar", "quantidade"),
				Arguments.of("central_movimentacao_lancar", "precoUnitario"), Arguments.of("central_movimentacao_lancar", "taxas"),
				Arguments.of("central_movimentacao_editar", "valor"), Arguments.of("central_movimentacao_editar", "quantidade"),
				Arguments.of("central_movimentacao_editar", "precoUnitario"), Arguments.of("central_movimentacao_editar", "taxas"),
				Arguments.of("central_saldo_manual", "valor"), Arguments.of("central_simular_aporte", "valor"));
	}

	// port: test_spec48_investimentos_central.py::test_d8_schema_dos_valores_e_so_texto
	@ParameterizedTest
	@MethodSource("camposDeValor")
	void ca11c_16_schema_dos_valores_e_so_texto(String nome, String campo) {
		assertThat(propriedade(nome, campo).get("type").asString()).isEqualTo("string");
	}

	// port: test_spec48_investimentos_central.py::test_d3_descricoes_mandam_achar_o_id_numa_consulta_e_respeitar_editavel
	@ParameterizedTest
	@ValueSource(strings = {"central_movimentacao_editar", "central_movimentacao_excluir"})
	void ca11c_13_descricoes_mandam_achar_o_id_numa_consulta_e_respeitar_editavel(String nome) {
		String d = ferramenta(nome).get("description").asString();
		assertThat(d).contains("central_movimentacoes").contains("SEMPRE").contains("escolh").contains("sozinho").contains("editavel: false")
				.contains("motivo");
	}

	// port: test_spec48_investimentos_central.py::test_d3_consulta_cita_id_e_editavel_e_o_editar_nao_expoe_tipo
	@Test
	void ca11c_13_consulta_cita_id_e_editavel_e_o_editar_nao_expoe_tipo() {
		String d = ferramenta("central_movimentacoes").get("description").asString();
		assertThat(d).contains("id").contains("editavel").contains("motivo");
		JsonNode editar = ferramenta("central_movimentacao_editar").get("input_schema");
		assertThat(editar.get("properties").has("tipo")).isFalse();
		assertThat(editar.get("required").toString()).isEqualTo("[\"id\"]");
		assertThat(editar.get("properties").get("limpar").get("items").get("enum").toString()).isEqualTo("[\"obs\",\"taxas\"]");
	}

	// port: test_spec48_investimentos_central.py::test_d4_lancar_orienta_duas_das_tres_e_nao_estimar
	@Test
	void ca11c_12_lancar_orienta_duas_das_tres_e_nao_estimar() {
		JsonNode f = ferramenta("central_movimentacao_lancar");
		assertThat(f.get("description").asString()).contains("duas das três").contains("nunca estime");
		assertThat(f.get("input_schema").get("properties").get("tipo").get("enum").toString())
				.isEqualTo("[\"COMPRA\",\"VENDA\",\"PROVENTO\",\"APLICACAO\",\"RESGATE\"]");
		assertThat(f.get("input_schema").get("required").toString()).isEqualTo("[\"tipo\",\"ativo\"]");
	}

	// port: test_spec48_investimentos_central.py::test_d9_desfazer_cita_movimentacao_saldo_e_snapshot
	@Test
	void ca11c_16_desfazer_cita_movimentacao_saldo_e_snapshot() {
		String d = ferramenta("central_desfazer").get("description").asString();
		for (String trecho : List.of("movimentação de investimento", "id novo", "saldo manual", "snapshot", "edição de um lançamento", "compra marcada")) {
			assertThat(d).as(trecho).contains(trecho);
		}
	}

	// port: test_spec48_investimentos_central.py::test_log_leva_o_rotulo_sem_id_nem_valores
	@Test
	void ca11c_19_log_leva_o_rotulo_sem_id_nem_valores() throws Exception {
		rodar("central_movimentacao_editar", "id", 31, "valor", "152,30", "obs", "segredo do dono");
		rodar("central_movimentacao_excluir", "id", 31);
		rodar("central_saldo_manual", "ativo", "CDB secreto", "valor", "987,65");
		String log = this.log.tudo();
		assertThat(log).contains("/movimentacoes/{id}").contains("/saldos-manuais");
		for (String vazado : List.of("152", "segredo do dono", "CDB secreto", "987", "/movimentacoes/31")) {
			assertThat(log).doesNotContain(vazado);
		}
	}

	// --- D8: textos livres ---

	static Stream<Object> textosComControle() {
		return Stream.of("a\u0000b", "a\u0007b", "\ud800a", "a\udc00", "a\u001b[0m", "a\tb\u0000");
	}

	// port: test_spec48_investimentos_central.py::test_d8_texto_com_controle_ou_surrogate_solto_e_recusado
	@ParameterizedTest
	@MethodSource("textosComControle")
	void ca11c_9_texto_com_controle_ou_surrogate_solto_e_recusado(String texto) {
		var chamadas = new LinkedHashMap<Map<String, Object>, String>();
		chamadas.put(entrada("tipo", "PROVENTO", "ativo", texto, "valor", "1"), "central_movimentacao_lancar");
		chamadas.put(entrada("tipo", "PROVENTO", "ativo", "X", "valor", "1", "obs", texto), "central_movimentacao_lancar");
		chamadas.put(entrada("tipo", "PROVENTO", "ativo", "X", "valor", "1", "subtipo", texto), "central_movimentacao_lancar");
		chamadas.put(entrada("id", 31, "ativo", texto), "central_movimentacao_editar");
		chamadas.put(entrada("id", 31, "obs", texto), "central_movimentacao_editar");
		chamadas.put(entrada("ativo", texto, "valor", "1"), "central_saldo_manual");
		chamadas.put(entrada("ativo", texto), "central_movimentacoes");
		for (var par : chamadas.entrySet()) {
			var e = recusa(par.getValue(), par.getKey());
			assertThat(ehErroCentral(e)).as(par.getValue() + " " + par.getKey()).isTrue();
			assertThat(ehIncerto(e)).as(par.getValue() + " " + par.getKey()).isFalse();
		}
		semPedidos();
	}

	// port: test_spec48_investimentos_central.py::test_d8_obs_aceita_quebra_de_linha_mas_ativo_nao
	@Test
	void ca11c_9_obs_aceita_quebra_de_linha_mas_ativo_nao() throws Exception {
		rodar("central_movimentacao_editar", "id", 31, "obs", "a\nb\tc");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'obs':'a\\nb\\tc'}"));
		assertThat(recusa("central_movimentacao_editar", "id", 31, "ativo", "a\nb").getMessage()).contains("numa linha só");
	}

	// port: test_spec48_investimentos_central.py::test_d8_limites_contam_unidades_utf16
	@Test
	void ca11c_9_limites_contam_unidades_utf16() throws Exception {
		assertThat(recusa("central_saldo_manual", "ativo", "😀".repeat(61), "valor", "1").getMessage()).contains("no máximo 120");
		rodar("central_saldo_manual", "ativo", "😀".repeat(60), "valor", "1");
		assertThat(recusa("central_movimentacao_editar", "id", 31, "obs", "😀".repeat(501)).getMessage()).contains("no máximo 1000");
		rodar("central_movimentacao_editar", "id", 31, "obs", "😀".repeat(500));
		assertThat(central.pedidos()).hasSize(2);
	}

	// port: test_spec48_investimentos_central.py::test_d8_resultado_nada_mudou_vale_tambem_em_replay
	@Test
	void ca11c_8_resultado_nada_mudou_vale_tambem_em_replay() throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "Nada mudou: igual.", "chave", "K")).com("Idempotent-Replay", "true"));
		assertThat(rodar("central_movimentacao_editar", "id", 31, "valor", "1")).isEqualTo("Nada mudou: igual.");
	}

	// --- Volta 1 ---

	// port: test_spec48_investimentos_central.py::test_v1_limite_maximo_e_50_como_no_contrato
	@Test
	void ca11c_13_limite_maximo_e_50_como_no_contrato() throws Exception {
		rodar("central_movimentacoes", "limite", 50);
		assertThat(recusa("central_movimentacoes", "limite", 51).getMessage()).contains("Limite inválido");
		assertThat(propriedade("central_movimentacoes", "limite").get("maximum").asInt()).isEqualTo(50);
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_spec48_investimentos_central.py::test_v1_descricao_da_consulta_avisa_dos_30_dias
	@Test
	void ca11c_13_descricao_da_consulta_avisa_dos_30_dias() {
		String d = ferramenta("central_movimentacoes").get("description").asString();
		assertThat(d).contains("últimos 30 dias").contains("desde").contains("ate").contains("a compra de março");
	}

	// port: test_spec48_investimentos_central.py::test_v1_so_o_valor_pergunta_preco_ou_quantidade_e_nao_preenche_no_codigo
	@Test
	void ca11c_12_so_o_valor_pergunta_preco_ou_quantidade_e_nao_preenche_no_codigo() {
		var e = recusa("central_movimentacao_lancar", "tipo", "COMPRA", "ativo", "bitcoin", "valor", "R$ 500");
		assertThat(e.getMessage()).contains("pergunte o preço pago ou a quantidade recebida").contains("central_carteira");
		semPedidos();
		String d = ferramenta("central_movimentacao_lancar").get("description").asString();
		for (String trecho : List.of("preço pago ou a quantidade recebida", "central_carteira", "cotacaoDesatualizada", "6 casas", "confirme")) {
			assertThat(d).as(trecho).contains(trecho);
		}
	}

	static Stream<Arguments> ativosEquivalentes() {
		return Stream.of(Arguments.of("bbas3", "BBAS3"), Arguments.of(" Bbas3 ", "bbas3"), Arguments.of("btc", "BTC"));
	}

	// port: test_spec48_investimentos_central.py::test_v1_ativo_em_codigo_sobe_em_maiusculas_e_a_retentativa_reusa_a_chave
	@ParameterizedTest
	@MethodSource("ativosEquivalentes")
	void ca11c_17_ativo_em_codigo_sobe_em_maiusculas_e_a_retentativa_reusa_a_chave(String a, String b) {
		central.regra(p -> p.ordem() == 1 ? Resp.silencio() : escrita(p, "ok"));
		String m = mid("MAT48");
		var saidas = emTurno(m, () -> exec("central_movimentacao_lancar", entrada("tipo", "COMPRA", "ativo", a, "quantidade", "10", "valor", "275")),
				() -> exec("central_movimentacao_lancar", entrada("tipo", "COMPRA", "ativo", b, "quantidade", "10", "valor", "275")));
		assertThat(ehIncerto((Exception) saidas.getFirst())).isTrue();
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
		assertThat(pedido(0).texto()).isEqualTo(pedido(1).texto());
		assertThat(corpo(pedido(0)).get("ativo").asString()).isEqualTo(a.strip().toUpperCase());
	}

	static Stream<Arguments> ativosComoVieram() {
		return Stream.of(Arguments.of("  banco do brasil ", "banco do brasil"), Arguments.of("CDB-INTER", "CDB-INTER"),
				Arguments.of("abcdefghijklm", "abcdefghijklm"), Arguments.of("abcdefghijkl", "ABCDEFGHIJKL"), Arguments.of("Itaú", "Itaú"));
	}

	// port: test_spec48_investimentos_central.py::test_v1_ativo_com_espaco_hifen_ou_longo_vai_como_veio
	@ParameterizedTest
	@MethodSource("ativosComoVieram")
	void ca11c_9_ativo_com_espaco_hifen_ou_longo_vai_como_veio(String entrada, String esperado) throws Exception {
		rodar("central_saldo_manual", "ativo", entrada, "valor", "1");
		rodar("central_movimentacao_editar", "id", 31, "ativo", entrada);
		assertThat(central.pedidos().stream().map(p -> corpo(p).get("ativo").asString()).toList()).containsExactly(esperado, esperado);
	}

	static Stream<Arguments> negativosComMilhar() {
		var l = new ArrayList<Arguments>();
		for (String campo : List.of("quantidade", "precoUnitario", "valor", "taxas")) {
			for (Object valor : List.<Object>of("-2.300", "-1.000", "R$ -1.000", -2300)) {
				l.add(Arguments.of(campo, valor));
			}
		}
		return l.stream();
	}

	// port: test_spec48_investimentos_central.py::test_v1_negativo_com_milhar_diz_negativo_e_nao_ambiguo
	@ParameterizedTest
	@MethodSource("negativosComMilhar")
	void ca11c_9_negativo_com_milhar_diz_negativo_e_nao_ambiguo(String campo, Object valor) {
		var a = entrada("tipo", "COMPRA", "ativo", "X", "quantidade", "1", "valor", "1");
		a.put(campo, valor);
		var e = recusa("central_movimentacao_lancar", a);
		assertThat(e.getMessage()).contains("negativo").doesNotContain("ambíguo");
		assertThat(recusa("central_saldo_manual", "ativo", "CDB", "valor", valor).getMessage()).contains("negativo");
	}

	// port: test_spec48_investimentos_central.py::test_v1_subtipo_validado_contra_a_lista_com_a_lista_na_mensagem
	@Test
	void ca11c_9_subtipo_validado_contra_a_lista_com_a_lista_na_mensagem() throws Exception {
		var subtipos = List.of("DIVIDENDO", "JCP", "RENDIMENTO_FII", "JUROS_CUPOM", "REEMBOLSO", "ALUGUEL_ACOES");
		for (String ok : subtipos) {
			rodar("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "subtipo", " " + ok.toLowerCase() + " ");
		}
		assertThat(central.pedidos().stream().map(p -> corpo(p).get("subtipo").asString()).toList()).containsExactlyElementsOf(subtipos);
		for (Object ruim : List.<Object>of("BONUS", "x", 5)) {
			var e = recusa("central_movimentacao_lancar", "tipo", "PROVENTO", "ativo", "X", "valor", "1", "subtipo", ruim);
			assertThat(e.getMessage().contains("DIVIDENDO, JCP, RENDIMENTO_FII, JUROS_CUPOM, REEMBOLSO, ALUGUEL_ACOES") || e.getMessage().contains("texto"))
					.as(e.getMessage()).isTrue();
		}
		assertThat(recusa("central_movimentacao_editar", "id", 31, "subtipo", "BONUS").getMessage()).contains("DIVIDENDO, JCP");
	}

	// port: test_spec48_investimentos_central.py::test_v1_desde_depois_de_ate_e_recusado
	@Test
	void ca11c_13_desde_depois_de_ate_e_recusado() throws Exception {
		var e = recusa("central_movimentacoes", "desde", "2026-10-02", "ate", "2026-10-01");
		assertThat(e.getMessage()).isEqualTo("Período inválido: desde (2026-10-02) é depois de ate (2026-10-01).");
		rodar("central_movimentacoes", "desde", "2026-10-01", "ate", "2026-10-01");
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_spec48_investimentos_central.py::test_v1_editar_com_tipo_none_ignora_e_com_valor_recusa_com_orientacao
	@Test
	void ca11c_13_editar_com_tipo_nulo_ignora_e_com_valor_recusa_com_orientacao() throws Exception {
		rodar("central_movimentacao_editar", "id", 31, "tipo", null, "valor", "1");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'valor':'1'}"));
		assertThat(recusa("central_movimentacao_editar", "id", 31, "tipo", "COMPRA", "valor", "1").getMessage())
				.contains("O tipo não muda; para corrigir os outros campos, mande-os sem o tipo");
		assertThat(recusa("central_movimentacao_editar", "id", 31, "tipo", "").getMessage()).contains("mande-os sem o tipo");
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_spec48_investimentos_central.py::test_v1_chave_reutilizada_sem_descricao_usa_texto_neutro
	@Test
	void ca11c_8_chave_reutilizada_sem_descricao_usa_texto_neutro() throws Exception {
		responderJson(409, mapa("erro", "chave_reutilizada", "original", mapa("chave", "M48:1")));
		for (String nome : ESCRITAS_48) {
			String r = rodar(nome, args48(nome));
			assertThat(r).startsWith("Já estava feito na Central").contains("a operação original desta mensagem").doesNotContain("registrada")
					.doesNotContain("lançad");
		}
	}
}
