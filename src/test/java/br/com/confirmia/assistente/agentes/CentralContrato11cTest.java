package br.com.confirmia.assistente.agentes;

import static br.com.confirmia.assistente.agentes.CentralContratoTest.doc;
import static br.com.confirmia.assistente.agentes.CentralContratoTest.operacao;
import static br.com.confirmia.assistente.agentes.CentralContratoTest.problemasDaRequisicao;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.2 (contrato, D3): a cópia do OpenAPI tem o SHA-256 {@code 456adc58...} (blob do commit 1b75827 da Central, que traz
 * os contratos das specs 14, 15 e 16); o validador portado de {@code test_contrato_central.py} cobre PUT, PATCH, DELETE sem corpo e
 * {@code null}; porte das 13 funções novas: 3 {@code ca46_8}, 4 {@code ca47_9}, {@code test_validador_aponta_patch_e_delete_fora_do_contrato},
 * 4 {@code ca48_11} e {@code test_validador_aponta_put_fora_do_contrato}.
 */
@Timeout(300)
class CentralContrato11cTest extends BaseDaCentral11c {

	static final String CAMINHO_CONTAS = PREFIXO + "/contas-orcamento";

	private static Set<String> nomes(JsonNode objeto) {
		var s = new LinkedHashSet<String>();
		objeto.propertyNames().forEach(s::add);
		return s;
	}

	private static Set<String> cabecalhos(JsonNode op) {
		var s = new LinkedHashSet<String>();
		for (JsonNode p : op.path("parameters")) {
			if ("header".equals(p.path("in").asString())) {
				s.add(p.get("name").asString().toLowerCase());
			}
		}
		return s;
	}

	private static Map<String, JsonNode> propriedadesDasFerramentas(List<JsonNode> ferramentas) {
		var m = new java.util.HashMap<String, JsonNode>();
		ferramentas.forEach(f -> m.put(f.get("name").asString(), f.get("input_schema").get("properties")));
		return m;
	}

	private List<String> problemasDeTodos(JsonNode doc) {
		var erros = new ArrayList<String>();
		central.pedidos().forEach(p -> erros.addAll(problemasDaRequisicao(doc, p)));
		return erros;
	}

	@Test
	void ca11c_2_o_openapi_tem_o_sha_do_python_novo_e_a_versao_1() throws Exception {
		byte[] bytes = Files.readAllBytes(CentralContratoTest.CONTRATO);
		assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))
				.isEqualTo("456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f");
		assertThat(doc().get("info").get("version").asString()).isEqualTo("1");
	}

	// port: test_contrato_central.py::test_ca46_8_os_tres_caminhos_dos_gastos_fixos_e_seus_metodos
	@Test
	void ca11c_2_os_tres_caminhos_dos_gastos_fixos_e_seus_metodos() throws Exception {
		JsonNode paths = doc().get("paths");
		assertThat(nomes(paths.get(CAMINHO_CONTAS))).isEqualTo(Set.of("get", "post"));
		assertThat(nomes(paths.get(CAMINHO_CONTAS + "/ajustar"))).isEqualTo(Set.of("post"));
		assertThat(nomes(paths.get(CAMINHO_CONTAS + "/encerrar"))).isEqualTo(Set.of("post"));
		var consulta = new ArrayList<String>();
		for (JsonNode p : paths.get(CAMINHO_CONTAS).get("get").get("parameters")) {
			if ("query".equals(p.get("in").asString())) {
				consulta.add(p.get("name").asString());
			}
		}
		assertThat(consulta).containsExactly("competencia");
		for (String caminho : List.of(CAMINHO_CONTAS + "/ajustar", CAMINHO_CONTAS + "/encerrar")) {
			JsonNode op = paths.get(caminho).get("post");
			assertThat(cabecalhos(op)).contains("idempotency-key");
			JsonNode sch = op.get("responses").get("200").get("content").properties().iterator().next().getValue().get("schema");
			assertThat(sch.get("$ref").asString()).endsWith("/RespostaCriacao");
		}
	}

	// port: test_contrato_central.py::test_ca46_8_campos_que_o_cliente_manda_e_le_existem
	@Test
	void ca11c_2_campos_que_o_cliente_manda_e_le_existem() throws Exception {
		JsonNode schemas = doc().get("components").get("schemas");
		JsonNode ajuste = schemas.get("AjusteContaRequest");
		assertThat(nomes(ajuste.get("properties"))).containsAll(Set.of("conta", "valor", "diaVencimento", "aPartirDe", "escopo"));
		assertThat(ajuste.get("required").toString()).isEqualTo("[\"conta\"]");
		assertThat(ajuste.get("properties").get("escopo").get("enum").toString()).isEqualTo("[\"MES\",\"DAQUI_EM_DIANTE\"]");
		JsonNode encerrar = schemas.get("EncerrarContaRequest");
		assertThat(nomes(encerrar.get("properties"))).isEqualTo(Set.of("conta", "aPartirDe"));
		var obrigatorios = new LinkedHashSet<String>();
		encerrar.get("required").forEach(n -> obrigatorios.add(n.asString()));
		assertThat(obrigatorios).isEqualTo(Set.of("conta", "aPartirDe"));
		assertThat(nomes(schemas.get("RespostaCriacao").get("properties"))).containsAll(Set.of("descricao", "chave"));
		assertThat(nomes(schemas.get("ListaContas").get("properties"))).containsAll(Set.of("competencia", "contas", "texto"));
	}

	// port: test_contrato_central.py::test_ca46_8_ajuste_e_encerramento_montam_requisicoes_do_contrato
	@Test
	void ca11c_2_ajuste_e_encerramento_montam_requisicoes_do_contrato() throws Exception {
		rodar("central_conta_ajustar", "conta", "luz", "valor", "2.300", "diaVencimento", 10, "aPartirDe", "2026-12", "escopo", "DAQUI_EM_DIANTE");
		rodar("central_conta_encerrar", "conta", "academia", "aPartirDe", "2026-12");
		rodar("central_contas");
		assertThat(central.pedidos().stream().map(p -> p.metodo() + " " + p.caminho()).toList()).containsExactly(
				"POST " + CAMINHO_CONTAS + "/ajustar", "POST " + CAMINHO_CONTAS + "/encerrar", "GET " + CAMINHO_CONTAS);
		assertThat(problemasDeTodos(doc())).isEmpty();
	}

	// port: test_contrato_central.py::test_ca47_9_caminhos_e_metodos_das_cinco_existem_no_contrato
	@Test
	void ca11c_2_caminhos_e_metodos_das_cinco_existem_no_contrato() throws Exception {
		JsonNode doc = doc();
		var rotas = List.of(List.of("PATCH", LANCAMENTO), List.of("DELETE", LANCAMENTO), List.of("PATCH", PENDENCIA),
				List.of("POST", CAMINHO_CONTAS), List.of("POST", COMPRA));
		for (var r : rotas) {
			JsonNode op = operacao(doc, r.get(0), r.get(1));
			assertThat(op).as(r.toString()).isNotNull();
			assertThat(op.isNull()).isFalse();
			assertThat(cabecalhos(op)).as(r.toString()).contains("idempotency-key");
		}
	}

	// port: test_contrato_central.py::test_ca47_9_id_e_gerado_nas_consultas
	@Test
	void ca11c_2_id_e_gerado_nas_consultas() throws Exception {
		JsonNode schemas = doc().get("components").get("schemas");
		assertThat(schemas.get("LancamentoConsulta").get("properties").get("id").get("type").asString()).isEqualTo("integer");
		assertThat(schemas.get("LancamentoConsulta").get("properties").get("gerado").get("type").asString()).isEqualTo("boolean");
		assertThat(schemas.get("ItemCompraConsulta").get("properties").get("id").get("type").asString()).isEqualTo("integer");
	}

	private static boolean aceitaNull(JsonNode definicao) {
		JsonNode tipo = definicao.get("type");
		if (tipo.isArray()) {
			for (JsonNode t : tipo) {
				if ("null".equals(t.asString())) {
					return true;
				}
			}
			return false;
		}
		return tipo.asString().contains("null");
	}

	// port: test_contrato_central.py::test_ca47_9_campos_das_ferramentas_existem_nos_schemas_e_o_enum_de_limpar_bate
	@Test
	void ca11c_2_campos_das_ferramentas_existem_nos_schemas_e_o_enum_de_limpar_bate() throws Exception {
		JsonNode schemas = doc().get("components").get("schemas");
		var ferramentas = propriedadesDasFerramentas(centralDoCerebro.ferramentas());
		var pares = Map.of("central_lancamento_editar", "EdicaoLancamentoRequest", "central_pendencia_editar", "EdicaoPendenciaRequest",
				"central_conta_criar", "NovaContaRequest", "central_compra_comprar", "CompraRequest");
		pares.forEach((nome, schema) -> {
			var proprios = nomes(ferramentas.get(nome));
			proprios.removeAll(Set.of("id", "limpar"));
			assertThat(nomes(schemas.get(schema).get("properties"))).as(nome).containsAll(proprios);
		});
		for (var par : Map.of("central_lancamento_editar", "EdicaoLancamentoRequest", "central_pendencia_editar", "EdicaoPendenciaRequest").entrySet()) {
			var anulaveis = new LinkedHashSet<String>();
			for (var e : schemas.get(par.getValue()).get("properties").properties()) {
				if (aceitaNull(e.getValue())) {
					anulaveis.add(e.getKey());
				}
			}
			var enumLimpar = new LinkedHashSet<String>();
			ferramentas.get(par.getKey()).get("limpar").get("items").get("enum").forEach(n -> enumLimpar.add(n.asString()));
			assertThat(enumLimpar).as(par.getKey()).isEqualTo(anulaveis);
		}
	}

	// port: test_contrato_central.py::test_ca47_9_patch_com_null_e_delete_sem_corpo_passam_pelo_validador
	@Test
	void ca11c_2_patch_com_null_e_delete_sem_corpo_passam_pelo_validador() throws Exception {
		rodar("central_lancamento_editar", "id", 12, "limpar", List.of("obs", "formaPagamento"));
		rodar("central_pendencia_editar", "id", 7, "limpar", List.of("prazo"));
		rodar("central_lancamento_excluir", "id", 12);
		assertThat(central.pedidos().stream().map(p -> p.metodo()).toList()).containsExactly("PATCH", "PATCH", "DELETE");
		assertThat(problemasDeTodos(doc())).isEmpty();
	}

	// port: test_contrato_central.py::test_validador_aponta_patch_e_delete_fora_do_contrato
	@Test
	void ca11c_2_o_validador_aponta_patch_e_delete_fora_do_contrato() throws Exception {
		JsonNode doc = doc();
		var erros = problemasDaRequisicao(doc,
				CentralContratoTest.pedido("PATCH", PREFIXO + "/lancamentos/1", Map.of("Idempotency-Key", "k:1"), "{\"inventado\":1}"));
		assertThat(erros).anyMatch(e -> e.contains("campo 'inventado'"));
		assertThat(problemasDaRequisicao(doc, CentralContratoTest.pedido("DELETE", PREFIXO + "/lancamentos/1", Map.of(), "")))
				.anyMatch(e -> e.contains("sem Idempotency-Key"));
		assertThat(problemasDaRequisicao(doc, CentralContratoTest.pedido("DELETE", PREFIXO + "/lancamentos/1", Map.of("Idempotency-Key", "k:1"), "{\"a\":1}")))
				.anyMatch(e -> e.contains("não leva corpo"));
	}

	// port: test_contrato_central.py::test_ca48_11_caminhos_e_metodos_existem_no_contrato
	@Test
	void ca11c_2_caminhos_e_metodos_das_oito_existem_no_contrato() throws Exception {
		JsonNode doc = doc();
		record Rota(String metodo, String caminho, boolean comChave) {
		}
		var rotas = List.of(new Rota("POST", MOVIMENTACOES, true), new Rota("GET", MOVIMENTACOES, false), new Rota("PATCH", MOVIMENTACAO, true),
				new Rota("DELETE", MOVIMENTACAO, true), new Rota("PUT", SALDOS, true), new Rota("POST", SNAPSHOTS, true),
				new Rota("GET", PREFIXO + "/carteira/simular-aporte", false), new Rota("GET", PREFIXO + "/independencia", false));
		for (Rota r : rotas) {
			JsonNode op = operacao(doc, r.metodo(), r.caminho());
			assertThat(op).as(r.toString()).isNotNull();
			assertThat(cabecalhos(op).contains("idempotency-key")).as(r.toString()).isEqualTo(r.comChave());
		}
	}

	// port: test_contrato_central.py::test_ca48_11_campos_das_ferramentas_existem_nos_schemas
	@Test
	void ca11c_2_campos_das_ferramentas_de_investimento_existem_nos_schemas() throws Exception {
		JsonNode doc = doc();
		JsonNode schemas = doc.get("components").get("schemas");
		var ferramentas = propriedadesDasFerramentas(centralDoCerebro.ferramentas());
		var pares = Map.of("central_movimentacao_lancar", "MovimentacaoRequest", "central_movimentacao_editar", "EdicaoMovimentacaoRequest",
				"central_saldo_manual", "SaldoGravarRequest", "central_snapshot", "SnapshotGravarRequest");
		pares.forEach((nome, schema) -> {
			var proprios = nomes(ferramentas.get(nome));
			proprios.removeAll(Set.of("id", "limpar"));
			assertThat(nomes(schemas.get(schema).get("properties"))).as(nome).containsAll(proprios);
		});
		assertThat(ferramentas.get("central_movimentacao_editar").has("tipo")).isFalse();
		String descricao = schemas.get("EdicaoMovimentacaoRequest").get("description").asString();
		assertThat(descricao).contains("obs").contains("taxas").contains("null");
		var consulta = new LinkedHashSet<String>();
		operacao(doc, "GET", MOVIMENTACOES).get("parameters").forEach(p -> consulta.add(p.get("name").asString()));
		assertThat(nomes(ferramentas.get("central_movimentacoes"))).isEqualTo(consulta);
		var simular = new ArrayList<String>();
		operacao(doc, "GET", PREFIXO + "/carteira/simular-aporte").get("parameters").forEach(p -> simular.add(p.get("name").asString()));
		assertThat(simular).containsExactly("valor");
	}

	// port: test_contrato_central.py::test_ca48_11_itens_e_catalogo_tem_o_que_o_cliente_le
	@Test
	void ca11c_2_itens_e_catalogo_tem_o_que_o_cliente_le() throws Exception {
		JsonNode schemas = doc().get("components").get("schemas");
		assertThat(nomes(schemas.get("MovimentacaoItem").get("properties"))).containsAll(Set.of("id", "editavel", "motivo", "texto"));
		assertThat(nomes(schemas.get("ListaMovimentacoes").get("properties"))).containsAll(Set.of("itens", "texto"));
		assertThat(schemas.get("SimulacaoAporte").get("properties").has("texto")).isTrue();
		assertThat(schemas.get("IndependenciaConsulta").get("properties").has("texto")).isTrue();
		assertThat(nomes(schemas.get("AtivoCatalogo").get("properties"))).containsAll(Set.of("codigo", "nome", "classe", "precificacao"));
		assertThat(schemas.get("Catalogo").get("properties").has("ativos")).isTrue();
		var operacoes = new LinkedHashSet<String>();
		schemas.get("RespostaDesfazer").get("properties").get("operacao").get("enum").forEach(n -> operacoes.add(n.asString()));
		assertThat(operacoes).containsAll(Set.of("MOVIMENTACAO", "MOVIMENTACAO_EDITAR", "MOVIMENTACAO_EXCLUIR", "SALDO_MANUAL", "SNAPSHOT"));
	}

	// port: test_contrato_central.py::test_ca48_11_as_oito_montam_requisicoes_do_contrato
	@Test
	void ca11c_2_as_oito_montam_requisicoes_do_contrato() throws Exception {
		rodar("central_movimentacao_lancar", args("central_movimentacao_lancar"));
		rodar("central_movimentacao_editar", "id", 31, "taxas", "0,50", "limpar", List.of("obs"));
		rodar("central_movimentacao_excluir", "id", 31);
		rodar("central_saldo_manual", "ativo", "CDB Inter", "valor", "0");
		rodar("central_snapshot", "data", "2026-10-01", "atualizarCotacoes", false);
		rodar("central_movimentacoes", "ativo", "BBAS3", "desde", "2026-01-01", "ate", "2026-12-31", "tipo", "PROVENTO", "limite", 50);
		rodar("central_simular_aporte", "valor", "3000");
		rodar("central_independencia");
		assertThat(central.pedidos().stream().map(p -> p.metodo()).toList()).containsExactly("POST", "PATCH", "DELETE", "PUT", "POST", "GET", "GET", "GET");
		assertThat(problemasDeTodos(doc())).isEmpty();
	}

	// port: test_contrato_central.py::test_validador_aponta_put_fora_do_contrato
	@Test
	void ca11c_2_o_validador_aponta_put_fora_do_contrato() throws Exception {
		var erros = problemasDaRequisicao(doc(), CentralContratoTest.pedido("PUT", PREFIXO + "/saldos-manuais", Map.of(), "{\"inventado\":1}"));
		assertThat(erros).anyMatch(e -> e.contains("campo 'inventado'")).anyMatch(e -> e.contains("obrigatório"))
				.anyMatch(e -> e.contains("sem Idempotency-Key"));
	}

	@Test
	void ca11c_2_o_validador_aceita_null_no_corpo_so_onde_o_schema_aceita() throws Exception {
		JsonNode doc = doc();
		assertThat(problemasDaRequisicao(doc, CentralContratoTest.pedido("PATCH", LANCAMENTO, Map.of("Idempotency-Key", "k:1"), "{\"obs\":null}"))).isEmpty();
	}
}
