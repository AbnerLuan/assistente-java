package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.central.CentralFalsa.Pedido;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * CA11b.15 (D14): os 5 {@code test_ca34_9_*} (revisoes) e os 4 {@code test_ca19_10_*} (pendencias) sobre o OpenAPI copiado
 * ({@code docs/contrato/integracao-openapi.json}, o mesmo da 11a): caminhos, metodos, {@code RevisaoItem}, ausencia de
 * {@code Idempotency-Key} e de corpo nas marcacoes e o corpo da criacao dentro do {@code PendenciaRequest}. O validador de
 * requisicao e o da 11a ({@link CentralContratoTest}).
 */
@Timeout(300)
class PendenciasContratoTest extends BaseDaRotina {

	static final Path CONTRATO = Path.of("docs/contrato/integracao-openapi.json");
	static final String REVISOES = PREFIXO + "/revisoes";

	private static JsonNode doc() throws IOException {
		return JSON.readTree(Files.readString(CONTRATO, StandardCharsets.UTF_8));
	}

	private static JsonNode schema(JsonNode doc, String nome) {
		return doc.get("components").get("schemas").get(nome);
	}

	private static JsonNode ref(JsonNode doc, JsonNode s) {
		if (s.has("$ref")) {
			String r = s.get("$ref").asString();
			return schema(doc, r.substring(r.lastIndexOf('/') + 1));
		}
		return s;
	}

	private static Set<String> chaves(JsonNode obj) {
		var s = new LinkedHashSet<String>();
		obj.propertyNames().forEach(s::add);
		return s;
	}

	private static JsonNode primeiroConteudo(JsonNode resposta) {
		return resposta.get("content").properties().iterator().next().getValue();
	}

	private static Set<String> nomes(JsonNode doc, String metodo, String caminho, String onde) {
		var s = new LinkedHashSet<String>();
		for (JsonNode p : doc.get("paths").get(PREFIXO + caminho).get(metodo).path("parameters")) {
			if (onde.equals(p.get("in").asString())) {
				s.add(p.get("name").asString());
			}
		}
		return s;
	}

	// port: test_ca34_9_revisao_item_tem_os_campos_que_o_cliente_le
	@Test
	void ca11b_15_revisao_item_tem_os_campos_que_o_cliente_le() throws Exception {
		JsonNode props = schema(doc(), "RevisaoItem").get("properties");
		assertThat(chaves(props)).contains("competencia", "geradaEm", "texto", "atualizada", "enviadaEm", "dados");
		assertThat(props.get("competencia").get("type").asString()).isEqualTo("string");
		assertThat(props.get("texto").get("type").asString()).isEqualTo("string");
		assertThat(props.get("geradaEm").get("type").asString()).isEqualTo("string");
		assertThat(props.get("geradaEm").get("format").asString()).isEqualTo("date-time");
		assertThat(props.get("atualizada").get("type").asString()).isEqualTo("boolean");
	}

	// port: test_ca34_9_os_tres_caminhos_das_revisoes_e_seus_metodos
	@Test
	void ca11b_15_os_tres_caminhos_das_revisoes_e_seus_metodos() throws Exception {
		JsonNode doc = doc();
		JsonNode paths = doc.get("paths");
		assertThat(chaves(paths.get(REVISOES + "/pendentes"))).containsExactly("get");
		assertThat(chaves(paths.get(REVISOES + "/{competencia}"))).containsExactly("get");
		assertThat(chaves(paths.get(REVISOES + "/{competencia}/enviada"))).containsExactly("post");
		JsonNode pendentes = primeiroConteudo(paths.get(REVISOES + "/pendentes").get("get").get("responses").get("200")).get("schema");
		assertThat(pendentes.get("type").asString()).isEqualTo("array");
		assertThat(pendentes.get("items").get("$ref").asString()).endsWith("/RevisaoItem");
		for (String caminho : List.of(REVISOES + "/{competencia}", REVISOES + "/{competencia}/enviada")) {
			for (var op : paths.get(caminho).properties()) {
				var emPath = new ArrayList<String>();
				for (JsonNode p : op.getValue().get("parameters")) {
					if ("path".equals(p.get("in").asString())) {
						emPath.add(p.get("name").asString());
					}
				}
				assertThat(emPath).containsExactly("competencia");
				JsonNode sch = primeiroConteudo(op.getValue().get("responses").get("200")).get("schema");
				assertThat(sch.get("$ref").asString()).endsWith("/RevisaoItem");
			}
		}
	}

	// port: test_ca34_9_marcar_enviada_nao_declara_idempotency_key_nem_corpo
	@Test
	void ca11b_15_marcar_enviada_nao_declara_idempotency_key_nem_corpo() throws Exception {
		JsonNode doc = doc();
		JsonNode op = doc.get("paths").get(REVISOES + "/{competencia}/enviada").get("post");
		assertThat(op.has("requestBody")).isFalse();
		assertThat(nomes(doc, "post", "/revisoes/{competencia}/enviada", "header").stream().map(String::toLowerCase)).doesNotContain("idempotency-key");
		assertThat(doc.get("paths").get(REVISOES + "/{competencia}").get("get").get("summary").asString()).contains("revisao_inexistente");
	}

	// port: test_ca34_9_rotina_monta_requisicoes_do_contrato
	@Test
	void ca11b_15_a_rotina_das_revisoes_monta_requisicoes_do_contrato() throws Exception {
		JsonNode doc = doc();
		falsa.pendentes.add(rev());
		assertThat(voltaRev()).isEqualTo(1);
		assertThat(central.pedidos().stream().map(p -> p.metodo() + " " + p.caminho()).toList())
			.containsExactly("GET " + REVISOES + "/pendentes", "POST " + REVISOES + "/2026-09/enviada");
		for (Pedido p : central.pedidos()) {
			assertThat(CentralContratoTest.problemasDaRequisicao(doc, p)).as(p.alvo()).isEmpty();
			assertThat(p.temHeader("idempotency-key")).isFalse();
		}
	}

	// port: test_ca34_9_ferramenta_revisao_monta_o_get_do_contrato
	@Test
	void ca11b_15_a_ferramenta_revisao_monta_o_get_do_contrato() throws Exception {
		central.roteiro(Resp.json(200, java.util.Map.of("competencia", "2026-09", "texto", "T", "geradaEm", GERADA)));
		assertThat(exec("central_revisao", entrada("competencia", "2026-09"))).isEqualTo("T");
		assertThat(central.pedidos()).hasSize(1);
		var p = primeiroPedido();
		assertThat(p.metodo() + " " + p.caminho()).isEqualTo("GET " + REVISOES + "/2026-09");
		assertThat(CentralContratoTest.problemasDaRequisicao(doc(), p)).isEmpty();
	}

	// port: test_ca19_10_todo_caminho_e_metodo_usado_existe
	@Test
	void ca11b_15_todo_caminho_e_metodo_usado_pelas_pendencias_e_pela_rotina_existe_no_contrato() throws Exception {
		JsonNode doc = doc();
		for (String nome : PendenciasCentralTest.NOVAS_PENDENCIA) {
			exec(nome, PendenciasCentralTest.argsDe(nome));
		}
		exec("central_resumo");
		falsa.lembretes.add(item());
		volta();
		var usados = new LinkedHashSet<String>();
		for (Pedido p : central.pedidos()) {
			usados.add(p.metodo().toLowerCase() + " " + p.relativo().replaceAll("/pendencias/[0-9]+/", "/pendencias/{id}/"));
		}
		assertThat(usados).containsExactlyInAnyOrder("post /pendencias", "get /pendencias", "post /pendencias/{id}/concluir",
				"post /pendencias/{id}/reabrir", "get /resumo", "get /pendencias/lembretes", "post /pendencias/{id}/lembrete-enviado");
		for (String u : usados) {
			String[] partes = u.split(" ");
			assertThat(doc.get("paths").has(PREFIXO + partes[1])).as(u).isTrue();
			assertThat(doc.get("paths").get(PREFIXO + partes[1]).has(partes[0])).as(u).isTrue();
		}
		for (Pedido p : central.pedidos()) {
			assertThat(CentralContratoTest.problemasDaRequisicao(doc, p)).as(p.alvo()).isEmpty();
		}
	}

	// port: test_ca19_10_corpo_da_criacao_cabe_no_pendencia_request
	@Test
	void ca11b_15_o_corpo_da_criacao_cabe_no_pendencia_request() throws Exception {
		JsonNode doc = doc();
		exec("central_pendencia_criar", entrada("titulo", "Pagar IPVA", "observacao", "cota única", "prazo", "2036-10-24", "prioridade", "alta",
				"lembrar_em", "2036-10-22T08:00"));
		JsonNode corpo = primeiroPedido().json();
		JsonNode sch = ref(doc, doc.get("paths").get(PREFIXO + "/pendencias").get("post").get("requestBody").get("content")
			.get("application/json").get("schema"));
		assertThat(chaves(sch.get("properties"))).containsAll(chaves(corpo));
		assertThat(chaves(corpo)).containsExactlyInAnyOrder("titulo", "observacao", "prazo", "prioridade", "lembrarEm");
		var obrigatorios = new ArrayList<String>();
		sch.path("required").forEach(r -> obrigatorios.add(r.asString()));
		assertThat(List.of("titulo")).containsAll(obrigatorios);
		var enumPrioridade = new ArrayList<String>();
		sch.get("properties").get("prioridade").get("enum").forEach(e -> enumPrioridade.add(e.asString()));
		assertThat(enumPrioridade).containsExactly("NORMAL", "ALTA");
		assertThat(sch.get("properties").get("lembrarEm").get("format").asString()).isEqualTo("date-time");
		assertThat(sch.get("properties").get("prazo").get("format").asString()).isEqualTo("date");
	}

	// port: test_ca19_10_parametros_e_cabecalhos
	@Test
	void ca11b_15_parametros_e_cabecalhos_das_pendencias() throws Exception {
		JsonNode doc = doc();
		assertThat(nomes(doc, "get", "/pendencias", "query")).contains("status", "ate");
		for (String c : List.of("/pendencias", "/pendencias/{id}/concluir", "/pendencias/{id}/reabrir")) {
			assertThat(nomes(doc, "post", c, "header")).as(c).contains("Idempotency-Key");
		}
		assertThat(nomes(doc, "post", "/pendencias/{id}/lembrete-enviado", "header")).doesNotContain("Idempotency-Key");
		for (String c : List.of("/pendencias/{id}/concluir", "/pendencias/{id}/reabrir", "/pendencias/{id}/lembrete-enviado")) {
			assertThat(nomes(doc, "post", c, "path")).as(c).contains("id");
			assertThat(doc.get("paths").get(PREFIXO + c).get("post").has("requestBody")).as(c).isFalse();
		}
	}

	// port: test_ca19_10_campos_das_respostas_que_o_cliente_le
	@Test
	void ca11b_15_campos_das_respostas_que_o_cliente_le() throws Exception {
		JsonNode doc = doc();
		for (String c : List.of("/pendencias", "/pendencias/{id}/concluir", "/pendencias/{id}/reabrir")) {
			JsonNode r = ref(doc, primeiroConteudo(doc.get("paths").get(PREFIXO + c).get("post").get("responses").get("200")).get("schema"));
			assertThat(chaves(r.get("properties"))).as(c).contains("id", "descricao", "chave", "operacao");
			var ops = new ArrayList<String>();
			r.get("properties").get("operacao").get("enum").forEach(e -> ops.add(e.asString()));
			assertThat(ops).contains("PENDENCIA", "PENDENCIA_CONCLUIR", "PENDENCIA_REABRIR");
		}
		for (String c : List.of("/pendencias", "/pendencias/lembretes")) {
			JsonNode lista = ref(doc, primeiroConteudo(doc.get("paths").get(PREFIXO + c).get("get").get("responses").get("200")).get("schema"));
			assertThat(chaves(lista.get("properties"))).contains("itens", "texto");
			JsonNode pendencia = ref(doc, lista.get("properties").get("itens").get("items"));
			assertThat(chaves(pendencia.get("properties"))).contains("id", "texto", "titulo", "observacao", "status", "lembrarEm");
			var status = new ArrayList<String>();
			pendencia.get("properties").get("status").get("enum").forEach(e -> status.add(e.asString()));
			assertThat(status).contains("FEITO");
		}
		JsonNode resumo = ref(doc, primeiroConteudo(doc.get("paths").get(PREFIXO + "/resumo").get("get").get("responses").get("200")).get("schema"));
		JsonNode tarefas = ref(doc, resumo.get("properties").get("tarefas"));
		assertThat(chaves(tarefas.get("properties"))).contains("atrasadas", "hoje", "itens");
		var ops = new ArrayList<String>();
		schema(doc, "RespostaDesfazer").get("properties").get("operacao").get("enum").forEach(e -> ops.add(e.asString()));
		assertThat(ops).contains("PENDENCIA", "PENDENCIA_CONCLUIR", "PENDENCIA_REABRIR");
	}
}
