package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import tools.jackson.databind.JsonNode;

/** CA09.15: contrato (OpenAPI do Python), catálogo de permissões e auditoria (D13) das duas rotas. */
class PasseContratoEAuditoriaTest extends PasseBase {

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mapeamento;

	private static JsonNode operacao(String perfil, String caminho) {
		return ContratoDasRotasNovasTest.openapi(perfil).get("paths").get(caminho).get("post");
	}

	@ParameterizedTest
	@ValueSource(strings = { "pessoal", "atendimento" })
	void ca09_15_as_duas_rotas_estao_no_openapi_so_com_post_e_no_java_com_o_mesmo_metodo(String perfil) {
		for (String caminho : List.of("/api/auth/passe", "/api/auth/passe/trocar")) {
			var metodos = new ArrayList<String>();
			ContratoDasRotasNovasTest.openapi(perfil).get("paths").get(caminho).propertyNames().forEach(metodos::add);
			assertThat(metodos).containsExactly("post");
			var doJava = new ArrayList<String>();
			mapeamento.getHandlerMethods().keySet().forEach(info -> {
				var caminhos = info.getPathPatternsCondition() == null ? java.util.Set.<String>of()
						: info.getPathPatternsCondition().getPatternValues();
				if (caminhos.contains(caminho)) {
					info.getMethodsCondition().getMethods().forEach(m -> doJava.add(m.name().toLowerCase()));
				}
			});
			assertThat(doJava).as("métodos do Java em " + caminho).containsExactly("post");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "pessoal", "atendimento" })
	void ca09_15_parametros_corpo_e_respostas_batem_com_o_openapi(String perfil) {
		JsonNode emitir = operacao(perfil, "/api/auth/passe");
		var params = new ArrayList<String>();
		emitir.get("parameters").forEach(p -> params.add(p.get("in").asString() + ":" + p.get("name").asString()));
		assertThat(params).containsExactly("header:authorization");
		assertThat(emitir.has("requestBody")).isFalse();
		assertThat(emitir.get("responses").has("200")).isTrue();
		JsonNode trocar = operacao(perfil, "/api/auth/passe/trocar");
		assertThat(trocar.has("parameters")).isFalse();
		assertThat(trocar.get("requestBody").get("required").asBoolean()).isTrue();
		JsonNode schema = trocar.get("requestBody").get("content").get("application/json").get("schema");
		assertThat(schema.get("required").get(0).asString()).isEqualTo("passe");
		assertThat(schema.get("properties").get("passe").get("type").asString()).isEqualTo("string");
		assertThat(schema.get("properties").get("passe").get("minLength").asInt()).isEqualTo(1);
		assertThat(schema.get("properties").get("passe").get("maxLength").asInt()).isEqualTo(4096);
		assertThat(trocar.get("responses").has("200")).isTrue();
	}

	@Test
	void ca09_15_min_e_max_length_do_openapi_valem_no_java() {
		JsonNode passe = operacao("pessoal", "/api/auth/passe/trocar").get("requestBody").get("content")
			.get("application/json").get("schema").get("properties").get("passe");
		int min = passe.get("minLength").asInt();
		int max = passe.get("maxLength").asInt();
		espera422(trocar("a".repeat(min - 1)), "string_too_short", "String should have at least 1 character", "body",
				"passe");
		recusado(trocar("a".repeat(min), ip(2)));
		// com max caracteres o corpo passa de 4096 bytes: vale o limite do corpo (o string_too_long é inalcançável)
		espera422(trocar("a".repeat(max), ip(3)), "too_long", "corpo grande demais", "body");
	}

	@Test
	void ca09_15_catalogo_so_master_para_o_emitir_e_sem_sessao_para_o_trocar() {
		JsonNode catalogo;
		try {
			catalogo = JSON.readTree(new ClassPathResource("catalogo-python.json").getInputStream());
		}
		catch (java.io.IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
		var soMaster = new ArrayList<String>();
		catalogo.get("so_master").forEach(p -> soMaster.add(p.get(0).asString() + " " + p.get(1).asString()));
		var semSessao = new ArrayList<String>();
		catalogo.get("sem_sessao").forEach(p -> semSessao.add(p.get(0).asString() + " " + p.get(1).asString()));
		assertThat(soMaster).contains("POST /api/auth/passe").doesNotContain("POST /api/auth/passe/trocar");
		assertThat(semSessao).contains("POST /api/auth/passe/trocar").doesNotContain("POST /api/auth/passe");
	}

	@Test
	void ca09_15_passe_continua_so_do_master_com_o_recurso_ligado() {
		// port: painel/test_spec13_permissoes.py::test_ca13_4_passe_continua_so_do_master_com_o_recurso_ligado
		configurar("segredo-master-do-passe-com-mais-de-32-bytes-x", "https://outro.invalid");
		var r = enviar("POST", URL_PASSE, usuarioComTudo("ana.tudo"), "{}".getBytes(), "application/json", null);
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).doesNotContain("passe=");
		assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"master\"}");
		var dono = enviar("POST", URL_PASSE, tokenDoDono(), "{}".getBytes(), "application/json", null);
		assertThat(status(dono)).isEqualTo(200);
		registrar(corpo(dono).get("url").asString().split("#passe=", 2)[1]);
	}

	// --- auditoria (D13) ---

	private List<Object> resumo(Map<String, Object> l) {
		return List.of(String.valueOf(l.get("usuario_id")), l.get("login"), l.get("metodo"), l.get("rota"),
				String.valueOf(l.get("alvo")), l.get("status"));
	}

	@Test
	void ca09_15_dono_com_200_vira_linha() {
		pedirPasse();
		assertThat(auditoriaTodas()).hasSize(1);
		assertThat(resumo(auditoriaTodas().get(0))).containsExactly("null", "master", "POST", "/api/auth/passe", "null",
				200L);
	}

	@Test
	void ca09_15_dono_com_404_desligado_vira_linha() {
		desligar();
		assertThat(status(emitirComo(tokenDoDono()))).isEqualTo(404);
		assertThat(auditoriaTodas().stream().map(this::resumo).toList())
			.containsExactly(List.of("null", "master", "POST", "/api/auth/passe", "null", 404L));
	}

	@Test
	void ca09_15_usuario_com_403_master_vira_linha_com_o_login() {
		long id = criarUsuario("ana.audit", Map.of());
		assertThat(status(emitirComo(tokenDoUsuario(id)))).isEqualTo(403);
		var linhas = auditoriaTodas();
		assertThat(linhas).hasSize(1);
		assertThat(resumo(linhas.get(0))).containsExactly(String.valueOf(id), "ana.audit", "POST", "/api/auth/passe",
				"null", 403L);
	}

	@Test
	void ca09_15_401_do_emitir_nao_vira_linha() {
		assertThat(status(emitirComo(null))).isEqualTo(401);
		assertThat(status(emitirComo("lixo"))).isEqualTo(401);
		assertThat(status(emitirComo(hs256(mapa("sub", "admin", "iat", agoraEpoch(), "exp", agoraEpoch() + 60), MASTER))))
			.isEqualTo(401);
		assertThat(auditoriaTodas()).isEmpty();
	}

	@Test
	void ca09_15_o_trocar_nunca_vira_linha_com_qualquer_corpo() {
		// port: painel/test_spec13_usuarios.py::test_volta1_corpo_nao_json_em_rota_fora_da_api_nao_vira_linha (o trocar)
		trocarCru("{x".getBytes());
		trocarCru("{x".getBytes(), "application/json", "²", ip(2));
		trocarCru(new byte[5000], "application/json", null, ip(3));
		recusado(trocar("lixo", ip(4)));
		aceito(trocar(passe(), ip(5)));
		for (int i = 0; i < LIMITE; i++) {
			trocar("lixo", ip(6));
		}
		assertThat(status(trocar("lixo", ip(6)))).isEqualTo(429);
		desligar();
		assertThat(status(trocar("lixo", ip(7)))).isEqualTo(404);
		// com sessão de dono junto, ainda assim nada
		chamar(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL_TROCAR)
			.header("Authorization", bearer(tokenDoDono()))
			.contentType("application/json")
			.content("{x"));
		assertThat(auditoriaTodas()).isEmpty();
	}
}
