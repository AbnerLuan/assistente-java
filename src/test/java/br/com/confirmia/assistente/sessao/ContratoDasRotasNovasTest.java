package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import tools.jackson.databind.JsonNode;

/**
 * CA04.15: parâmetros, corpos e status das rotas novas iguais ao docs/contrato/openapi-python-*.json. As rotas são lidas
 * do OpenAPI (nada fixado à mão além da lista de rotas do recorte, D1).
 */
class ContratoDasRotasNovasTest extends BaseDeSessao {

	private static final String[][] ROTAS = { { "post", "/api/auth/login" }, { "post", "/api/auth/renovar" },
			{ "post", "/api/auth/senha" }, { "get", "/api/eu" }, { "get", "/api/usuarios" }, { "post", "/api/usuarios" },
			{ "get", "/api/usuarios/{id}" }, { "put", "/api/usuarios/{id}" }, { "delete", "/api/usuarios/{id}" },
			{ "post", "/api/usuarios/{id}/senha" }, { "get", "/api/auditoria" } };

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

	private static JsonNode operacao(String perfil, String metodo, String caminho) {
		return openapi(perfil).get("paths").get(caminho).get(metodo);
	}

	@Test
	void ca04_15_toda_rota_do_recorte_esta_nos_dois_openapis_e_no_java_com_o_mesmo_metodo() {
		var rotasJava = new ArrayList<String>();
		mapeamento.getHandlerMethods().keySet().forEach(info -> {
			var caminhos = info.getPathPatternsCondition() == null ? java.util.Set.<String>of()
					: info.getPathPatternsCondition().getPatternValues();
			info.getMethodsCondition().getMethods().forEach(m -> caminhos.forEach(c -> rotasJava.add(m.name().toLowerCase() + " " + c)));
		});
		for (String[] rota : ROTAS) {
			for (String perfil : new String[] { "pessoal", "atendimento" }) {
				assertThat(operacao(perfil, rota[0], rota[1])).as(perfil + " " + rota[0] + " " + rota[1]).isNotNull();
			}
			assertThat(rotasJava).as("Java tem " + rota[0] + " " + rota[1]).contains(rota[0] + " " + rota[1]);
		}
	}

	@Test
	void ca04_15_o_java_nao_declara_metodo_a_mais_nas_rotas_do_recorte() {
		var rotasJava = new ArrayList<String>();
		mapeamento.getHandlerMethods().keySet().forEach(info -> {
			var caminhos = info.getPathPatternsCondition() == null ? java.util.Set.<String>of()
					: info.getPathPatternsCondition().getPatternValues();
			info.getMethodsCondition().getMethods().forEach(m -> caminhos.forEach(c -> rotasJava.add(m.name().toLowerCase() + " " + c)));
		});
		for (String caminho : new String[] { "/api/auth/login", "/api/auth/renovar", "/api/auth/senha", "/api/eu",
				"/api/usuarios", "/api/usuarios/{id}", "/api/usuarios/{id}/senha", "/api/auditoria" }) {
			var declarados = new java.util.TreeSet<String>();
			openapi("pessoal").get("paths").get(caminho).propertyNames().forEach(m -> declarados.add(m + " " + caminho));
			var nojava = new java.util.TreeSet<String>(rotasJava.stream().filter(x -> x.endsWith(" " + caminho)).toList());
			assertThat(nojava).as(caminho).isEqualTo(declarados);
		}
	}

	private String sucessoDoOpenapi(String metodo, String caminho) {
		String sucesso = null;
		for (String codigo : operacao("pessoal", metodo, caminho).get("responses").propertyNames()) {
			if (codigo.startsWith("2")) {
				sucesso = codigo;
			}
		}
		return sucesso;
	}

	@Test
	void ca04_15_status_de_sucesso_de_cada_rota_e_o_do_openapi() {
		var dono = tokenDoDono();
		var alvo = criarPelaApi("alvo.x", Map.of());
		var apagar = criarPelaApi("apagar.x", Map.of());
		usuarioDoPython(LOGIN);
		String tokenAlvo = tokenDe(entrar("alvo.x", alvo.provisoria(), ip(78)));
		var resultados = new java.util.LinkedHashMap<String, MvcResult>();
		resultados.put("post /api/auth/login", entrar(LOGIN, SENHA, ip(77)));
		resultados.put("post /api/auth/renovar", semCorpo("POST", "/api/auth/renovar", tokenDoDonoComIat()));
		resultados.put("get /api/eu", obter("/api/eu", dono));
		resultados.put("get /api/usuarios", obter("/api/usuarios", dono));
		resultados.put("post /api/usuarios", json("POST", "/api/usuarios", dono, mapa("login", "novo.x", "nome", "N")));
		resultados.put("get /api/usuarios/{id}", obter("/api/usuarios/" + alvo.id(), dono));
		resultados.put("put /api/usuarios/{id}", json("PUT", "/api/usuarios/" + alvo.id(), dono, "{}"));
		resultados.put("post /api/usuarios/{id}/senha", semCorpo("POST", "/api/usuarios/" + apagar.id() + "/senha", dono));
		resultados.put("delete /api/usuarios/{id}", semCorpo("DELETE", "/api/usuarios/" + apagar.id(), dono));
		resultados.put("get /api/auditoria", obter("/api/auditoria", dono));
		resultados.put("post /api/auth/senha", json("POST", "/api/auth/senha", tokenAlvo,
				mapa("senha_atual", alvo.provisoria(), "senha_nova", SENHA_NOVA)));
		for (String[] rota : ROTAS) {
			var r = resultados.get(rota[0] + " " + rota[1]);
			assertThat(r).as(rota[0] + " " + rota[1]).isNotNull();
			assertThat(String.valueOf(status(r))).as(rota[0] + " " + rota[1]).isEqualTo(sucessoDoOpenapi(rota[0], rota[1]));
		}
	}

	@Test
	void ca04_15_authorization_ausente_da_401_em_toda_rota_com_sessao() {
		for (String[] rota : ROTAS) {
			if (rota[1].equals("/api/auth/login")) {
				continue;
			}
			var r = rota[0].equals("get") || rota[0].equals("delete") ? semCorpo(rota[0].toUpperCase(),
					rota[1].replace("{id}", "1"), null)
					: json(rota[0].toUpperCase(), rota[1].replace("{id}", "1"), null, "{}");
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(401);
		}
	}

	@Test
	void ca04_15_id_do_caminho_respeita_minimo_e_maximo_do_openapi() {
		for (String[] rota : ROTAS) {
			if (!rota[1].contains("{id}")) {
				continue;
			}
			JsonNode id = null;
			for (JsonNode p : operacao("pessoal", rota[0], rota[1]).get("parameters")) {
				if (p.get("name").asString().equals("id")) {
					id = p.get("schema");
				}
			}
			assertThat(id).isNotNull();
			long min = id.get("minimum").asLong();
			long max = id.get("maximum").asLong();
			for (String ruim : new String[] { String.valueOf(min - 1), "9223372036854775808" }) {
				assertThat(status(chamarId(rota, ruim))).as(rota[0] + " " + ruim).isEqualTo(422);
			}
			assertThat(status(chamarId(rota, String.valueOf(max)))).as(rota[0] + " max").isEqualTo(404);
		}
	}

	private MvcResult chamarId(String[] rota, String id) {
		String url = rota[1].replace("{id}", id);
		return rota[0].equals("put") ? json("PUT", url, tokenDoDono(), "{\"nome\": \"x\"}")
				: semCorpo(rota[0].toUpperCase(), url, tokenDoDono());
	}

	@ParameterizedTest
	@ValueSource(strings = { "limite", "antes_de" })
	void ca04_15_limites_numericos_da_auditoria_vem_do_openapi(String nome) {
		JsonNode schema = null;
		for (JsonNode p : operacao("pessoal", "get", "/api/auditoria").get("parameters")) {
			if (p.get("name").asString().equals(nome)) {
				schema = p.get("schema");
			}
		}
		assertThat(schema).isNotNull();
		if (schema.has("anyOf")) {
			schema = schema.get("anyOf").get(0);
		}
		long min = schema.get("minimum").asLong();
		long max = schema.get("maximum").asLong();
		assertThat(status(obter("/api/auditoria?" + nome + "=" + min, tokenDoDono()))).isEqualTo(200);
		assertThat(status(obter("/api/auditoria?" + nome + "=" + (min - 1), tokenDoDono()))).isEqualTo(422);
		assertThat(status(obter("/api/auditoria?" + nome + "=" + max, tokenDoDono()))).isEqualTo(200);
		assertThat(status(obter("/api/auditoria?" + nome + "=" + new java.math.BigInteger(String.valueOf(max)).add(
				java.math.BigInteger.ONE), tokenDoDono()))).isEqualTo(422);
	}

	@Test
	void ca04_15_limite_tem_padrao_50_e_so_os_parametros_do_openapi() {
		var params = new ArrayList<String>();
		for (JsonNode p : operacao("pessoal", "get", "/api/auditoria").get("parameters")) {
			params.add(p.get("name").asString());
			if (p.get("name").asString().equals("limite")) {
				assertThat(p.get("schema").get("default").asInt()).isEqualTo(50);
			}
		}
		assertThat(params).containsExactlyInAnyOrder("usuario", "desde", "ate", "antes_de", "limite", "authorization");
		for (int i = 0; i < 60; i++) {
			jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) VALUES "
					+ "(NULL, 'master', 'POST', '/api/numeros', NULL, 200, '2026-10-01T10:00:00')").update();
		}
		assertThat(corpo(obter("/api/auditoria", tokenDoDono())).get("itens").size()).isEqualTo(50);
		assertThat(corpo(obter("/api/auditoria", tokenDoDono())).get("proximo").isNull()).isFalse();
	}

	@Test
	void ca04_15_schemas_de_corpo_do_openapi_valem_no_java() {
		JsonNode schemas = openapi("pessoal").get("components").get("schemas");
		JsonNode usuarioIn = schemas.get("UsuarioIn");
		assertThat(usuarioIn.get("additionalProperties").asBoolean()).isFalse();
		int maxNome = usuarioIn.get("properties").get("nome").get("maxLength").asInt();
		List<String> obrigatorios = new ArrayList<>();
		usuarioIn.get("required").forEach(n -> obrigatorios.add(n.asString()));
		assertThat(obrigatorios).containsExactlyInAnyOrder("login", "nome");
		for (String falta : obrigatorios) {
			var corpo = mapa("login", "fulano", "nome", "F");
			corpo.remove(falta);
			assertThat(status(json("POST", "/api/usuarios", tokenDoDono(), corpo))).as(falta).isEqualTo(422);
		}
		assertThat(status(json("POST", "/api/usuarios", tokenDoDono(), mapa("login", "fulano", "nome", "x".repeat(maxNome))))).isEqualTo(201);
		assertThat(status(json("POST", "/api/usuarios", tokenDoDono(), mapa("login", "beltrano", "nome", "x".repeat(maxNome + 1))))).isEqualTo(422);
		assertThat(status(json("POST", "/api/usuarios", tokenDoDono(), mapa("login", "ciclano", "nome", "C", "extra", 1)))).isEqualTo(422);
		var update = schemas.get("UsuarioUpdate");
		assertThat(update.get("additionalProperties").asBoolean()).isFalse();
		assertThat(update.has("required")).isFalse();
		assertThat(schemas.get("LoginIn").get("required").get(0).asString()).isEqualTo("senha");
		assertThat(status(json("POST", "/api/auth/login", null, "{\"usuario\": \"x\"}"))).isEqualTo(422);
		int maxSenha = schemas.get("TrocaDeSenhaIn").get("properties").get("senha_atual").get("maxLength").asInt();
		assertThat(maxSenha).isEqualTo(1024);
		assertThat(status(json("POST", "/api/auth/senha", tokenDoDono(), mapa("senha_atual", "x".repeat(maxSenha + 1), "senha_nova", "y")))).isEqualTo(422);
	}

	@Test
	void ca04_15_enum_dos_niveis_do_openapi() {
		JsonNode enumNiveis = openapi("pessoal").get("components").get("schemas").get("UsuarioIn").get("properties")
			.get("permissoes").get("additionalProperties").get("enum");
		var niveis = new ArrayList<String>();
		enumNiveis.forEach(n -> niveis.add(n.asString()));
		assertThat(niveis).containsExactly("nenhum", "ver", "editar");
		var c = criarPelaApi("alvo", Map.of());
		for (String n : niveis) {
			assertThat(status(json("PUT", "/api/usuarios/" + c.id(), tokenDoDono(), mapa("permissoes", mapa("numeros", n)))))
				.isEqualTo(200);
		}
		assertThat(status(json("PUT", "/api/usuarios/" + c.id(), tokenDoDono(), mapa("permissoes", mapa("numeros", "tudo")))))
			.isEqualTo(422);
	}
}
