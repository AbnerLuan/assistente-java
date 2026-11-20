package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import tools.jackson.databind.JsonNode;

/**
 * CA05.15: parâmetros, corpos e status das rotas novas iguais a {@code docs/contrato/openapi-python-*.json}. As rotas, os
 * limites e os esquemas são lidos do OpenAPI (nada fixado à mão além da lista de rotas do recorte, D1). O {@code validar}
 * do catálogo aceitar a subida está provado por este contexto subir com todos os controllers novos.
 */
abstract class ContratoDoPainelBase extends BaseDePainel {

	/** As rotas do recorte da spec 05 (D1), como método e caminho do OpenAPI. */
	static final String[][] ROTAS = { { "get", "/api/status" }, { "get", "/api/opcoes" }, { "get", "/api/docs" },
			{ "get", "/api/docs/integracao" }, { "get", "/api/agentes" }, { "post", "/api/agentes" },
			{ "get", "/api/agentes/{id}" }, { "put", "/api/agentes/{id}" }, { "delete", "/api/agentes/{id}" },
			{ "post", "/api/agentes/{id}/duplicar" }, { "get", "/api/agentes/{id}/conversas" }, { "get", "/api/servicos" },
			{ "post", "/api/servicos" }, { "get", "/api/servicos/{id}" }, { "put", "/api/servicos/{id}" },
			{ "delete", "/api/servicos/{id}" }, { "post", "/api/servicos/testar" }, { "post", "/api/servicos/{id}/testar" } };

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mapeamento;

	static JsonNode openapi(String perfil) {
		try {
			return JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-python-" + perfil + ".json")));
		}
		catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	private JsonNode doc() {
		return openapi(perfil().toLowerCase());
	}

	private JsonNode operacao(String metodo, String caminho) {
		return doc().get("paths").get(caminho).get(metodo);
	}

	private List<String> rotasDoJava() {
		var rotas = new ArrayList<String>();
		mapeamento.getHandlerMethods().keySet().forEach(info -> {
			Set<String> caminhos = info.getPathPatternsCondition() == null ? Set.<String>of()
					: info.getPathPatternsCondition().getPatternValues();
			info.getMethodsCondition().getMethods()
				.forEach(m -> caminhos.forEach(c -> rotas.add(m.name().toLowerCase() + " " + c)));
		});
		return rotas;
	}

	@Test
	void ca05_15_toda_rota_do_recorte_esta_no_openapi_e_no_java_com_o_mesmo_metodo() {
		var java = rotasDoJava();
		for (String[] rota : ROTAS) {
			assertThat(operacao(rota[0], rota[1])).as(perfil() + " " + rota[0] + " " + rota[1]).isNotNull();
			assertThat(java).as("o Java tem " + rota[0] + " " + rota[1]).contains(rota[0] + " " + rota[1]);
		}
	}

	@Test
	void ca05_15_o_java_nao_declara_metodo_a_mais_nos_caminhos_do_recorte() {
		var java = rotasDoJava();
		var caminhos = new TreeSet<String>();
		for (String[] rota : ROTAS) {
			caminhos.add(rota[1]);
		}
		for (String caminho : caminhos) {
			var declarados = new TreeSet<String>();
			doc().get("paths").get(caminho).propertyNames().forEach(m -> declarados.add(m + " " + caminho));
			var noJava = new TreeSet<String>(java.stream().filter(x -> x.endsWith(" " + caminho)).toList());
			assertThat(noJava).as(caminho).isEqualTo(declarados);
		}
	}

	@Test
	void ca05_15_toda_operacao_declara_o_header_authorization() {
		for (String[] rota : ROTAS) {
			var nomes = new ArrayList<String>();
			operacao(rota[0], rota[1]).get("parameters").forEach(p -> nomes.add(p.get("name").asString()));
			assertThat(nomes).as(rota[0] + " " + rota[1]).contains("authorization");
		}
	}

	private String sucessoDoOpenapi(String metodo, String caminho) {
		String sucesso = null;
		for (String codigo : operacao(metodo, caminho).get("responses").propertyNames()) {
			if (codigo.startsWith("2")) {
				sucesso = codigo;
			}
		}
		return sucesso;
	}

	@Test
	void ca05_15_status_de_sucesso_de_cada_rota_e_o_do_openapi() {
		String dono = tokenDoDono();
		long agente = agente("Alvo");
		long descartavel = agente("Descartavel");
		long servico = servico("Alvo", "http://10.0.0.5/hook", "{}", 1, 0);
		long servicoDescartavel = servico("Descartavel", "http://10.0.0.5/hook", "{}", 1, 0);
		escreverDoc(nomeDoGuia(), "# Guia\n");
		escreverDoc("contrato-gateway-empresa.md", "# Contrato\n");
		var resultados = new java.util.LinkedHashMap<String, MvcResult>();
		resultados.put("get /api/status", obter("/api/status", dono));
		resultados.put("get /api/opcoes", obter("/api/opcoes", dono));
		resultados.put("get /api/docs", obter("/api/docs", dono));
		resultados.put("get /api/docs/integracao", obter("/api/docs/integracao", dono));
		resultados.put("get /api/agentes", obter("/api/agentes", dono));
		resultados.put("post /api/agentes", post("/api/agentes", dono, corpoDoAgente("Novo", "p")));
		resultados.put("get /api/agentes/{id}", obter("/api/agentes/" + agente, dono));
		resultados.put("put /api/agentes/{id}", put("/api/agentes/" + agente, dono, corpoDoAgente("Alvo", "p2")));
		resultados.put("post /api/agentes/{id}/duplicar", semCorpo("POST", "/api/agentes/" + agente + "/duplicar", dono));
		resultados.put("get /api/agentes/{id}/conversas", obter("/api/agentes/" + agente + "/conversas", dono));
		resultados.put("delete /api/agentes/{id}", apagar("/api/agentes/" + descartavel, dono));
		resultados.put("get /api/servicos", obter("/api/servicos", dono));
		resultados.put("post /api/servicos", post("/api/servicos", dono, corpoDoServico("Novo", "http://10.0.0.5/x")));
		resultados.put("get /api/servicos/{id}", obter("/api/servicos/" + servico, dono));
		resultados.put("put /api/servicos/{id}", put("/api/servicos/" + servico, dono,
				corpoDoServico("Alvo", "http://10.0.0.5/hook")));
		resultados.put("post /api/servicos/testar", post("/api/servicos/testar", dono, mapa("webhook_url", "http://127.0.0.1:1/x")));
		resultados.put("post /api/servicos/{id}/testar", semCorpo("POST", "/api/servicos/" + servico + "/testar", dono));
		resultados.put("delete /api/servicos/{id}", apagar("/api/servicos/" + servicoDescartavel, dono));
		for (String[] rota : ROTAS) {
			if (rota[1].equals("/api/docs/integracao") && !atendimento()) {
				continue; // no PESSOAL a rota existe no contrato mas responde 404 Not Found (D5)
			}
			var r = resultados.get(rota[0] + " " + rota[1]);
			assertThat(r).as(rota[0] + " " + rota[1]).isNotNull();
			assertThat(String.valueOf(status(r))).as(rota[0] + " " + rota[1] + ": " + texto(r))
				.isEqualTo(sucessoDoOpenapi(rota[0], rota[1]));
		}
	}

	@Test
	void ca05_15_authorization_ausente_da_401_em_toda_rota_com_sessao() {
		for (String[] rota : ROTAS) {
			if (rota[1].equals("/api/docs/integracao") && !atendimento()) {
				continue;
			}
			String url = rota[1].replace("{id}", "1");
			var r = rota[0].equals("get") || rota[0].equals("delete") ? semCorpo(rota[0].toUpperCase(), url, null)
					: json(rota[0].toUpperCase(), url, null, "{}");
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(401);
		}
	}

	@Test
	void ca05_15_id_do_caminho_respeita_minimo_e_maximo_do_openapi() {
		for (String[] rota : ROTAS) {
			if (!rota[1].contains("{id}")) {
				continue;
			}
			JsonNode id = null;
			for (JsonNode p : operacao(rota[0], rota[1]).get("parameters")) {
				if (p.get("name").asString().equals("id")) {
					id = p.get("schema");
				}
			}
			assertThat(id).as(rota[0] + " " + rota[1]).isNotNull();
			long min = id.get("minimum").asLong();
			long max = id.get("maximum").asLong();
			assertThat(min).isEqualTo(1);
			assertThat(max).isEqualTo(Long.MAX_VALUE);
			for (String ruim : new String[] { String.valueOf(min - 1), "9223372036854775808" }) {
				assertThat(status(chamarId(rota, ruim))).as(rota[0] + " " + rota[1] + " " + ruim).isEqualTo(422);
			}
			assertThat(status(chamarId(rota, String.valueOf(max)))).as(rota[0] + " " + rota[1] + " max").isEqualTo(404);
		}
	}

	private MvcResult chamarId(String[] rota, String id) {
		String url = rota[1].replace("{id}", id);
		return switch (rota[0]) {
			case "put" -> rota[1].startsWith("/api/agentes") ? put(url, tokenDoDono(), corpoDoAgente("x", "p"))
					: put(url, tokenDoDono(), corpoDoServico("x", "http://x"));
			default -> semCorpo(rota[0].toUpperCase(), url, tokenDoDono());
		};
	}

	// --- esquemas de corpo ---

	private JsonNode schema(String nome) {
		return doc().get("components").get("schemas").get(nome);
	}

	private static List<String> obrigatorios(JsonNode schema) {
		var lista = new ArrayList<String>();
		schema.get("required").forEach(n -> lista.add(n.asString()));
		return lista;
	}

	@Test
	void ca05_15_agente_in_do_openapi_vale_no_java() {
		JsonNode s = schema("AgenteIn");
		assertThat(s.has("additionalProperties")).as("sem additionalProperties: campo extra é ignorado").isFalse();
		assertThat(obrigatorios(s)).containsExactlyInAnyOrder("nome", "system_prompt");
		int max = s.get("properties").get("nome").get("maxLength").asInt();
		int min = s.get("properties").get("nome").get("minLength").asInt();
		assertThat(max).isEqualTo(100);
		assertThat(min).isEqualTo(1);
		assertThat(s.get("properties").get("system_prompt").get("minLength").asInt()).isEqualTo(1);
		assertThat(s.get("properties").get("modelo").get("default").asString()).isEqualTo("claude-sonnet-5");
		assertThat(s.get("properties").get("ativo").get("default").asBoolean()).isTrue();
		assertThat(s.get("properties").get("ferramentas").get("default").size()).isZero();
		for (String falta : obrigatorios(s)) {
			var corpo = mapa("nome", "Agente Teste", "system_prompt", "p");
			corpo.remove(falta);
			assertThat(status(post("/api/agentes", tokenDoDono(), corpo))).as(falta).isEqualTo(422);
		}
		assertThat(status(post("/api/agentes", tokenDoDono(), corpoDoAgente("x".repeat(max), "p")))).isEqualTo(201);
		assertThat(status(post("/api/agentes", tokenDoDono(), corpoDoAgente("y".repeat(max + 1), "p")))).isEqualTo(422);
		assertThat(status(post("/api/agentes", tokenDoDono(), corpoDoAgente("", "p")))).isEqualTo(422);
		assertThat(status(post("/api/agentes", tokenDoDono(), corpoDoAgente("z", "")))).isEqualTo(422);
		var criado = corpo(post("/api/agentes", tokenDoDono(), mapa("nome", "Padroes", "system_prompt", "p", "extra", 1)));
		assertThat(criado.get("modelo").asString()).isEqualTo("claude-sonnet-5");
		assertThat(criado.get("ativo").asBoolean()).isTrue();
	}

	@Test
	void ca05_15_servico_in_do_openapi_vale_no_java() {
		JsonNode s = schema("ServicoIn");
		assertThat(s.has("additionalProperties")).isFalse();
		assertThat(obrigatorios(s)).containsExactlyInAnyOrder("nome", "webhook_url");
		int max = s.get("properties").get("nome").get("maxLength").asInt();
		assertThat(max).isEqualTo(100);
		String padrao = s.get("properties").get("webhook_url").get("pattern").asString();
		assertThat(padrao).isEqualTo("^https?://");
		assertThat(s.get("properties").get("ativo").get("default").asBoolean()).isTrue();
		assertThat(s.get("properties").get("headers").get("additionalProperties").get("type").asString()).isEqualTo("string");
		assertThat(s.get("properties").get("permite_rede_interna").has("anyOf")).as("bool ou nulo").isTrue();
		for (String falta : obrigatorios(s)) {
			var corpo = mapa("nome", "Servico Teste", "webhook_url", "http://10.0.0.5/x");
			corpo.remove(falta);
			assertThat(status(post("/api/servicos", tokenDoDono(), corpo))).as(falta).isEqualTo(422);
		}
		assertThat(status(post("/api/servicos", tokenDoDono(), corpoDoServico("x".repeat(max), "http://10.0.0.5/x")))).isEqualTo(201);
		assertThat(status(post("/api/servicos", tokenDoDono(), corpoDoServico("y".repeat(max + 1), "http://10.0.0.5/x"))))
			.isEqualTo(422);
		assertThat(status(post("/api/servicos", tokenDoDono(), corpoDoServico("w", "ftp://x")))).isEqualTo(422);
		assertThat(status(post("/api/servicos", tokenDoDono(), mapa("nome", "ok", "webhook_url", "http://10.0.0.5/x", "extra", 1))))
			.isEqualTo(201);
	}

	@Test
	void ca05_15_servico_teste_in_do_openapi_vale_no_java() {
		JsonNode s = schema("ServicoTesteIn");
		assertThat(obrigatorios(s)).containsExactly("webhook_url");
		int max = s.get("properties").get("nome").get("maxLength").asInt();
		assertThat(max).isEqualTo(120);
		assertThat(s.get("properties").get("nome").get("default").asString()).isEmpty();
		assertThat(s.get("properties").get("webhook_url").get("pattern").asString()).isEqualTo("^https?://");
		assertThat(status(post("/api/servicos/testar", tokenDoDono(), mapa("nome", "x".repeat(max), "webhook_url", "http://10.0.0.5/x"))))
			.isEqualTo(200);
		assertThat(status(post("/api/servicos/testar", tokenDoDono(), mapa("nome", "x".repeat(max + 1), "webhook_url", "http://10.0.0.5/x"))))
			.isEqualTo(422);
		assertThat(status(post("/api/servicos/testar", tokenDoDono(), mapa("nome", "x")))).isEqualTo(422);
		assertThat(status(post("/api/servicos/testar", tokenDoDono(), mapa("webhook_url", "http://10.0.0.5/x")))).isEqualTo(200);
	}

	@Test
	void ca05_15_as_operacoes_de_escrita_apontam_para_os_esquemas_certos() {
		assertThat(operacao("post", "/api/agentes").get("requestBody").toString()).contains("AgenteIn");
		assertThat(operacao("put", "/api/agentes/{id}").get("requestBody").toString()).contains("AgenteIn");
		assertThat(operacao("post", "/api/servicos").get("requestBody").toString()).contains("ServicoIn");
		assertThat(operacao("put", "/api/servicos/{id}").get("requestBody").toString()).contains("ServicoIn");
		assertThat(operacao("post", "/api/servicos/testar").get("requestBody").toString()).contains("ServicoTesteIn");
		assertThat(operacao("post", "/api/agentes/{id}/duplicar").has("requestBody")).isFalse();
		assertThat(operacao("post", "/api/servicos/{id}/testar").has("requestBody")).isFalse();
		assertThat(Map.of("status", sucessoDoOpenapi("post", "/api/agentes"), "del", sucessoDoOpenapi("delete", "/api/agentes/{id}"),
				"dup", sucessoDoOpenapi("post", "/api/agentes/{id}/duplicar"))).containsEntry("status", "201")
			.containsEntry("del", "204").containsEntry("dup", "201");
	}
}
