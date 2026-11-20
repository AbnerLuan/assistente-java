package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import br.com.confirmia.assistente.nucleo.CatalogoDePermissoes;
import tools.jackson.databind.JsonNode;

/**
 * CA06.19: parâmetros, corpos e status das rotas novas iguais a {@code docs/contrato/openapi-python-*.json}, nos dois
 * perfis. As rotas, os limites, os padrões e os esquemas são lidos do OpenAPI (nada fixado à mão além da lista de rotas do
 * recorte, D1). O {@code validar} do catálogo aceitar a subida está provado por este contexto subir com os controllers
 * novos; o teste de catálogo confere que nenhuma rota de conversas, custos ou admins fica sem par.
 */
abstract class ContratoDeConversasBase extends BaseDeConversas {

	/** As 21 rotas do recorte (D1), como método e caminho do OpenAPI. */
	static final String[][] ROTAS = { { "get", "/api/conversas" }, { "post", "/api/conversas" },
			{ "get", "/api/conversas/{id}" }, { "put", "/api/conversas/{id}" }, { "delete", "/api/conversas/{id}" },
			{ "put", "/api/conversas/{id}/destino" }, { "post", "/api/conversas/{id}/limpar" },
			{ "get", "/api/conversas/{id}/mensagens" }, { "get", "/api/conversas/{id}/fatos" },
			{ "post", "/api/conversas/{id}/fatos" }, { "delete", "/api/conversas/{id}/fatos/{fato_id}" },
			{ "get", "/api/conversas/{id}/perfil" }, { "put", "/api/conversas/{id}/perfil" },
			{ "get", "/api/conversas/{id}/resumo" }, { "put", "/api/conversas/{id}/resumo" },
			{ "delete", "/api/conversas/{id}/resumo" }, { "get", "/api/conversas/{id}/custos" }, { "get", "/api/custos" },
			{ "get", "/api/admins" }, { "post", "/api/admins" }, { "delete", "/api/admins/{jid}" } };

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

	private JsonNode parametro(String metodo, String caminho, String nome) {
		for (JsonNode p : operacao(metodo, caminho).get("parameters")) {
			if (p.get("name").asString().equals(nome)) {
				return p;
			}
		}
		return null;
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

	// --- rotas ---

	@Test
	void ca06_19_toda_rota_do_recorte_esta_no_openapi_e_no_java_com_o_mesmo_metodo() {
		var java = rotasDoJava();
		assertThat(ROTAS.length).isEqualTo(21);
		for (String[] rota : ROTAS) {
			assertThat(operacao(rota[0], rota[1])).as(perfil() + " " + rota[0] + " " + rota[1]).isNotNull();
			assertThat(java).as("o Java tem " + rota[0] + " " + rota[1]).contains(rota[0] + " " + rota[1]);
		}
	}

	@Test
	void ca06_19_o_java_nao_declara_metodo_a_mais_nos_caminhos_do_recorte() {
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
	void ca06_19_o_openapi_nao_tem_outra_rota_de_conversas_custos_ou_admins_fora_da_lista() {
		var lista = new TreeSet<String>();
		for (String[] rota : ROTAS) {
			lista.add(rota[0] + " " + rota[1]);
		}
		var doOpenapi = new TreeSet<String>();
		doc().get("paths").propertyNames().forEach(caminho -> {
			if (caminho.startsWith("/api/conversas") || caminho.startsWith("/api/custos") || caminho.startsWith("/api/admins")) {
				doc().get("paths").get(caminho).propertyNames().forEach(m -> doOpenapi.add(m + " " + caminho));
			}
		});
		// /api/agentes/{id}/conversas é da spec 05; aqui só os três prefixos
		assertThat(doOpenapi).isEqualTo(lista);
	}

	@Test
	void ca06_19_toda_operacao_declara_o_header_authorization() {
		for (String[] rota : ROTAS) {
			var nomes = new ArrayList<String>();
			operacao(rota[0], rota[1]).get("parameters").forEach(p -> nomes.add(p.get("name").asString()));
			assertThat(nomes).as(rota[0] + " " + rota[1]).contains("authorization");
		}
	}

	@Test
	void ca06_19_nenhuma_rota_de_conversas_custos_ou_admins_fica_sem_par_no_catalogo() {
		for (String[] rota : ROTAS) {
			var exigencia = CatalogoDePermissoes.exigencia(rota[0].toUpperCase(), rota[1]);
			assertThat(exigencia).as("catálogo: " + rota[0] + " " + rota[1]).isNotNull();
			assertThat(exigencia[0]).isIn("conversas", "custos", "admins_whatsapp");
		}
		for (String rota : rotasDoJava()) {
			String[] partes = rota.split(" ", 2);
			if (partes[1].startsWith("/api/conversas") || partes[1].startsWith("/api/custos") || partes[1].startsWith("/api/admins")) {
				assertThat(CatalogoDePermissoes.exigencia(partes[0].toUpperCase(), partes[1])).as("catálogo: " + rota).isNotNull();
			}
		}
	}

	// --- status ---

	@Test
	void ca06_19_status_de_sucesso_de_cada_rota_e_o_do_openapi() {
		String dono = tokenDoDono();
		long a = novaConversa(JID_A);
		long descartavel = novaConversa(JID_B);
		long fato = fato(a, "f", "manual");
		sql("INSERT INTO admin (jid, criado_em) VALUES ('5521977770000@s.whatsapp.net', '2026-10-01T09:00:00')");
		var r = new LinkedHashMap<String, MvcResult>();
		r.put("get /api/conversas", obter("/api/conversas", dono));
		r.put("post /api/conversas", post("/api/conversas", dono, corpoDeConversa("5511900000099@s.whatsapp.net")));
		r.put("get /api/conversas/{id}", obter("/api/conversas/" + a, dono));
		r.put("put /api/conversas/{id}", put("/api/conversas/" + a, dono, mapa("apelido", "X")));
		r.put("put /api/conversas/{id}/destino", put("/api/conversas/" + a + "/destino", dono, corpoDeDestino()));
		r.put("post /api/conversas/{id}/limpar", semCorpo("POST", "/api/conversas/" + a + "/limpar", dono));
		r.put("get /api/conversas/{id}/mensagens", obter("/api/conversas/" + a + "/mensagens", dono));
		r.put("get /api/conversas/{id}/fatos", obter("/api/conversas/" + a + "/fatos", dono));
		r.put("post /api/conversas/{id}/fatos", post("/api/conversas/" + a + "/fatos", dono, mapa("texto", "novo")));
		r.put("delete /api/conversas/{id}/fatos/{fato_id}", apagar("/api/conversas/" + a + "/fatos/" + fato, dono));
		r.put("get /api/conversas/{id}/perfil", obter("/api/conversas/" + a + "/perfil", dono));
		r.put("put /api/conversas/{id}/perfil", put("/api/conversas/" + a + "/perfil", dono, mapa("conteudo_md", "p")));
		r.put("get /api/conversas/{id}/resumo", obter("/api/conversas/" + a + "/resumo", dono));
		r.put("put /api/conversas/{id}/resumo", put("/api/conversas/" + a + "/resumo", dono, mapa("resumo", "r")));
		r.put("delete /api/conversas/{id}/resumo", apagar("/api/conversas/" + a + "/resumo", dono));
		r.put("get /api/conversas/{id}/custos", obter("/api/conversas/" + a + "/custos", dono));
		r.put("get /api/custos", obter("/api/custos", dono));
		r.put("get /api/admins", obter("/api/admins", dono));
		r.put("post /api/admins", post("/api/admins", dono, mapa("jid", "5521977771111")));
		r.put("delete /api/admins/{jid}", apagar("/api/admins/5521977770000", dono));
		r.put("delete /api/conversas/{id}", apagar("/api/conversas/" + descartavel, dono));
		for (String[] rota : ROTAS) {
			var res = r.get(rota[0] + " " + rota[1]);
			assertThat(res).as(rota[0] + " " + rota[1]).isNotNull();
			assertThat(String.valueOf(status(res))).as(rota[0] + " " + rota[1] + ": " + texto(res))
				.isEqualTo(sucessoDoOpenapi(rota[0], rota[1]));
		}
	}

	@Test
	void ca06_19_authorization_ausente_da_401_em_toda_rota_com_sessao() {
		for (String[] rota : ROTAS) {
			String url = rota[1].replace("{id}", "1").replace("{fato_id}", "1").replace("{jid}", "5521977770000");
			var r = rota[0].equals("get") || rota[0].equals("delete") ? semCorpo(rota[0].toUpperCase(), url, null)
					: json(rota[0].toUpperCase(), url, null, "{}");
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(401);
		}
	}

	// --- parâmetros ---

	@Test
	void ca06_19_id_e_fato_id_do_caminho_respeitam_minimo_e_maximo_do_openapi() {
		for (String[] rota : ROTAS) {
			for (String nome : new String[] { "id", "fato_id" }) {
				if (!rota[1].contains("{" + nome + "}")) {
					continue;
				}
				var p = parametro(rota[0], rota[1], nome);
				assertThat(p).as(rota[0] + " " + rota[1] + " " + nome).isNotNull();
				var schema = p.get("schema");
				assertThat(schema.get("minimum").asLong()).isEqualTo(1);
				assertThat(schema.get("maximum").asLong()).isEqualTo(Long.MAX_VALUE);
				for (String ruim : new String[] { "0", "9223372036854775808" }) {
					String url = rota[1].replace("{id}", nome.equals("id") ? ruim : "1").replace("{fato_id}", ruim);
					var r = rota[0].equals("get") || rota[0].equals("delete") || rota[0].equals("post") && url.endsWith("/limpar")
							? semCorpo(rota[0].toUpperCase(), url, tokenDoDono())
							: json(rota[0].toUpperCase(), url, tokenDoDono(), "{}");
					assertThat(status(r)).as(rota[0] + " " + url).isEqualTo(422);
				}
			}
		}
	}

	@Test
	void ca06_19_os_parametros_de_query_tem_os_limites_e_o_padrao_do_openapi() {
		var limite = parametro("get", "/api/conversas/{id}/mensagens", "limite").get("schema");
		assertThat(limite.get("minimum").asLong()).isEqualTo(1);
		assertThat(limite.get("maximum").asLong()).isEqualTo(200);
		assertThat(limite.get("default").asLong()).isEqualTo(50);
		var dias = parametro("get", "/api/custos", "dias").get("schema");
		assertThat(dias.get("minimum").asLong()).isEqualTo(1);
		assertThat(dias.get("maximum").asLong()).isEqualTo(366);
		assertThat(dias.get("default").asLong()).isEqualTo(30);
		long a = novaConversa(JID_A);
		String dono = tokenDoDono();
		assertThat(status(obter("/api/conversas/" + a + "/mensagens?limite=0", dono))).isEqualTo(422);
		assertThat(status(obter("/api/conversas/" + a + "/mensagens?limite=200", dono))).isEqualTo(200);
		assertThat(status(obter("/api/conversas/" + a + "/mensagens?limite=201", dono))).isEqualTo(422);
		assertThat(status(obter("/api/custos?dias=0", dono))).isEqualTo(422);
		assertThat(status(obter("/api/custos?dias=366", dono))).isEqualTo(200);
		assertThat(status(obter("/api/custos?dias=367", dono))).isEqualTo(422);
		for (String q : new String[] { "numero_id", "antes_de" }) {
			String rota = q.equals("numero_id") ? "/api/conversas" : "/api/conversas/{id}/mensagens";
			var anyOf = parametro("get", rota, q).get("schema").get("anyOf").get(0);
			assertThat(anyOf.get("minimum").asLong()).as(q).isEqualTo(1);
			assertThat(anyOf.get("maximum").asLong()).as(q).isEqualTo(Long.MAX_VALUE);
			assertThat(parametro("get", rota, q).get("required").asBoolean()).isFalse();
		}
		assertThat(parametro("get", "/api/conversas", "autorizada").get("schema").get("anyOf").get(0).get("type").asString())
			.isEqualTo("boolean");
	}

	// --- esquemas de corpo ---

	private JsonNode schema(String nome) {
		return doc().get("components").get("schemas").get(nome);
	}

	private static List<String> obrigatorios(JsonNode schema) {
		var lista = new ArrayList<String>();
		if (schema.has("required")) {
			schema.get("required").forEach(n -> lista.add(n.asString()));
		}
		return lista;
	}

	@Test
	void ca06_19_as_operacoes_de_escrita_apontam_para_os_esquemas_certos() {
		Map<String, String> esperado = new LinkedHashMap<>();
		esperado.put("post /api/conversas", "ConversaIn");
		esperado.put("put /api/conversas/{id}", "ConversaUpdate");
		esperado.put("put /api/conversas/{id}/destino", "DestinoIn");
		esperado.put("post /api/conversas/{id}/fatos", "FatoIn");
		esperado.put("put /api/conversas/{id}/perfil", "PerfilIn");
		esperado.put("put /api/conversas/{id}/resumo", "ResumoIn");
		esperado.put("post /api/admins", "AdminIn");
		esperado.forEach((rota, modelo) -> {
			String[] p = rota.split(" ", 2);
			assertThat(operacao(p[0], p[1]).get("requestBody").toString()).as(rota).contains(modelo);
		});
		for (String[] rota : ROTAS) {
			if (!esperado.containsKey(rota[0] + " " + rota[1])) {
				assertThat(operacao(rota[0], rota[1]).has("requestBody")).as(rota[0] + " " + rota[1]).isFalse();
			}
		}
		assertThat(Map.of("post", sucessoDoOpenapi("post", "/api/conversas"), "fatos", sucessoDoOpenapi("post", "/api/conversas/{id}/fatos"),
				"admin", sucessoDoOpenapi("post", "/api/admins"), "del", sucessoDoOpenapi("delete", "/api/conversas/{id}")))
			.containsEntry("post", "201").containsEntry("fatos", "201").containsEntry("admin", "201").containsEntry("del", "204");
	}

	@Test
	void ca06_19_conversa_in_do_openapi_vale_no_java() {
		JsonNode s = schema("ConversaIn");
		assertThat(s.has("additionalProperties")).as("sem additionalProperties: campo extra é ignorado").isFalse();
		assertThat(obrigatorios(s)).containsExactlyInAnyOrder("jid", "destino_tipo");
		assertThat(s.get("properties").get("autorizada").get("default").asBoolean()).isTrue();
		assertThat(s.get("properties").get("responder_sempre").get("default").asBoolean()).isFalse();
		for (String falta : obrigatorios(s)) {
			var corpo = corpoDeConversa(JID_A);
			corpo.remove(falta);
			assertThat(status(post("/api/conversas", tokenDoDono(), corpo))).as(falta).isEqualTo(422);
		}
		var criada = corpo(post("/api/conversas", tokenDoDono(), corpoDeConversa(JID_A)));
		assertThat(criada.get("autorizada").asBoolean()).isTrue();
		assertThat(criada.get("responder_sempre").asBoolean()).isFalse();
	}

	@Test
	void ca06_19_conversa_update_do_openapi_vale_no_java_defaults_falsos_e_limite_minimo_zero() {
		JsonNode s = schema("ConversaUpdate");
		assertThat(obrigatorios(s)).isEmpty();
		assertThat(s.get("properties").get("autorizada").get("default").asBoolean()).isFalse();
		assertThat(s.get("properties").get("responder_sempre").get("default").asBoolean()).isFalse();
		assertThat(s.get("properties").get("limite_diario_usd").get("anyOf").get(0).get("minimum").asDouble()).isZero();
		long a = novaConversa(JID_A);
		assertThat(status(put("/api/conversas/" + a, tokenDoDono(), mapa("limite_diario_usd", 0)))).isEqualTo(200);
		assertThat(status(put("/api/conversas/" + a, tokenDoDono(), mapa("limite_diario_usd", -0.01)))).isEqualTo(422);
		assertThat(status(put("/api/conversas/" + a, tokenDoDono(), mapa()))).isEqualTo(200);
	}

	@Test
	void ca06_19_destino_fato_perfil_resumo_e_admin_in_do_openapi_valem_no_java() {
		assertThat(obrigatorios(schema("DestinoIn"))).containsExactly("tipo");
		assertThat(obrigatorios(schema("FatoIn"))).containsExactly("texto");
		assertThat(schema("FatoIn").get("properties").get("texto").get("minLength").asInt()).isEqualTo(1);
		assertThat(schema("FatoIn").get("properties").get("texto").has("maxLength")).as("fato sem máximo").isFalse();
		assertThat(obrigatorios(schema("PerfilIn"))).containsExactly("conteudo_md");
		assertThat(schema("PerfilIn").get("properties").get("conteudo_md").has("minLength")).as("perfil aceita vazio").isFalse();
		assertThat(obrigatorios(schema("ResumoIn"))).containsExactly("resumo");
		assertThat(schema("ResumoIn").get("properties").get("resumo").get("minLength").asInt()).isEqualTo(1);
		int max = schema("ResumoIn").get("properties").get("resumo").get("maxLength").asInt();
		assertThat(max).isEqualTo(8000);
		assertThat(obrigatorios(schema("AdminIn"))).containsExactly("jid");
		long a = novaConversa(JID_A);
		String dono = tokenDoDono();
		assertThat(status(put("/api/conversas/" + a + "/resumo", dono, mapa("resumo", "x".repeat(max))))).isEqualTo(200);
		assertThat(status(put("/api/conversas/" + a + "/resumo", dono, mapa("resumo", "x".repeat(max + 1))))).isEqualTo(422);
		assertThat(status(put("/api/conversas/" + a + "/perfil", dono, mapa("conteudo_md", "")))).isEqualTo(200);
		assertThat(status(post("/api/conversas/" + a + "/fatos", dono, mapa("texto", "x".repeat(100_000))))).isEqualTo(201);
		for (String falta : new String[] { "DestinoIn", "FatoIn", "PerfilIn", "ResumoIn", "AdminIn" }) {
			assertThat(schema(falta)).as(falta).isNotNull();
		}
	}
}
