package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/** CA04.8: GET /api/eu (catálogo do Python em catalogo-python.json); portado de test_spec13_usuarios.py. */
class EuTest extends BaseDeSessao {

	static JsonNode catalogo() {
		try (var in = EuTest.class.getResourceAsStream("/catalogo-python.json")) {
			return JSON.readTree(in);
		}
		catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	@Test
	void ca04_8_dono_recebe_o_corpo_do_python() {
		// port: test_eu_do_master_no_pessoal
		var r = obter("/api/eu", tokenDoDonoComIat());
		assertThat(status(r)).isEqualTo(200);
		var eu = corpo(r);
		assertThat(eu.get("tipo").asString()).isEqualTo("master");
		assertThat(eu.get("id").isNull()).isTrue();
		assertThat(eu.get("login").isNull()).isTrue();
		assertThat(eu.get("nome").asString()).isEqualTo("Administrador");
		assertThat(eu.get("trocar_senha").isBoolean()).isTrue();
		assertThat(eu.get("trocar_senha").asBoolean()).isFalse();
		assertThat(eu.get("perfil").asString()).isEqualTo(perfil());
		assertThat(eu.get("permissoes")).isEqualTo(catalogo().get("do_master").get(perfil()));
		assertThat(eu.get("funcoes")).isEqualTo(catalogo().get("catalogo_do_perfil").get(perfil()));
		assertThat(eu.size()).isEqualTo(8);
		assertThat(eu.get("funcoes").toString()).doesNotContain("atendimento_");
		assertThat(eu.get("permissoes").get("custos").asString()).isEqualTo("ver");
	}

	@Test
	void ca04_8_usuario_recebe_login_nome_permissoes_efetivas_e_sem_funcoes() {
		long id = criarUsuario("ana.teste", Map.of("numeros", "editar", "logs", "ver", "custos", "ver"));
		var eu = corpo(obter("/api/eu", tokenDoUsuarioComIat(id, 1)));
		assertThat(eu.size()).isEqualTo(7);
		assertThat(eu.get("tipo").asString()).isEqualTo("usuario");
		assertThat(eu.get("id").asLong()).isEqualTo(id);
		assertThat(eu.get("login").asString()).isEqualTo("ana.teste");
		assertThat(eu.get("nome").asString()).isEqualTo("ana.teste");
		assertThat(eu.get("trocar_senha").asBoolean()).isFalse();
		assertThat(eu.get("perfil").asString()).isEqualTo(perfil());
		assertThat(eu.get("permissoes")).isEqualTo(JSON.readTree("{\"custos\":\"ver\",\"logs\":\"ver\",\"numeros\":\"editar\"}"));
		assertThat(eu.has("funcoes")).isFalse();
	}

	@Test
	void ca04_8_permissao_gravada_a_mao_de_outro_perfil_ou_nivel_invalido_nao_aparece() {
		// port: test_ca13_3_eu_do_usuario_nao_mostra_funcao_de_outro_perfil; test_ca13_2_nivel_invalido_gravado_a_mao_nao_vale
		long id = criarUsuario("ana.teste",
				Map.of("atendimento_fila", "ver", "custos", "editar", "funcao_que_nao_existe", "editar", "numeros", "ver"));
		var eu = corpo(obter("/api/eu", tokenDoUsuarioComIat(id, 1)));
		assertThat(eu.get("permissoes")).isEqualTo(JSON.readTree("{\"numeros\":\"ver\"}"));
	}

	@Test
	void ca04_8_com_trocar_senha_alcanca_eu_e_senha_e_403_trocar_senha_no_resto() {
		// port: test_ca13_6_com_trocar_senha_eu_e_troca_respondem
		long id = criarUsuario("trocando", Map.of("numeros", "editar", "logs", "ver"), 1, 1, 1);
		String tok = tokenDoUsuarioComIat(id, 1);
		var eu = obter("/api/eu", tok);
		assertThat(status(eu)).isEqualTo(200);
		assertThat(corpo(eu).get("trocar_senha").asBoolean()).isTrue();
		assertThat(status(json("POST", "/api/auth/senha", tok, "{}"))).isEqualTo(422);
		for (String[] rota : new String[][] { { "GET", "/api/numeros" }, { "POST", "/api/numeros" },
				{ "GET", "/api/logs" }, { "GET", "/api/usuarios" }, { "GET", "/api/auditoria" },
				{ "POST", "/api/auth/renovar" }, { "PUT", "/api/usuarios/1" } }) {
			var r = rota[0].equals("GET") ? obter(rota[1], tok) : json(rota[0], rota[1], tok, "{}");
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(403);
			assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"trocar_senha\"}");
		}
	}

	@Test
	void ca04_8_sem_token_ou_token_ruim_401_e_metodos_de_escrita_405() {
		// port: test_usuario_nao_se_promove_pelo_eu_nem_por_metodo_trocado
		assertThat(status(obter("/api/eu", null))).isEqualTo(401);
		assertThat(status(obter("/api/eu", "lixo"))).isEqualTo(401);
		long id = criarUsuario("ana.teste", Map.of());
		for (String metodo : new String[] { "POST", "PUT", "PATCH", "DELETE" }) {
			assertThat(status(json(metodo, "/api/eu", tokenDoUsuarioComIat(id, 1), "{\"tipo\":\"master\"}")))
				.as(metodo)
				.isEqualTo(405);
		}
		assertThat(corpo(obter("/api/eu", tokenDoUsuarioComIat(id, 1))).get("tipo").asString()).isEqualTo("usuario");
	}

	@ParameterizedTest
	@ValueSource(strings = { "u:999999", "u:abc", "u:0", "u:01", "U:1", "u: 1", "u:-1" })
	void ca04_8_token_de_usuario_forjado_ou_inexistente_401(String sub) {
		// port: test_tokens_forjados (parte)
		criarUsuario("ana.teste", Map.of());
		assertThat(status(obter("/api/eu", assinarMapa(padrao(sub, 1L))))).isEqualTo(401);
	}

	@Test
	void ca04_8_tokens_forjados_do_usuario_valido_401_e_o_certo_200() {
		// port: test_tokens_forjados
		long id = criarUsuario("ana.teste", Map.of("numeros", "ver"), 5, 1, 0);
		assertThat(status(obter("/api/eu", tokenDoUsuarioComIat(id, 5)))).isEqualTo(200);
		assertThat(status(obter("/api/eu", tokenDoUsuarioComIat(id, 4)))).isEqualTo(401);
		assertThat(status(obter("/api/eu", tokenDoUsuarioComIat(id, 6)))).isEqualTo(401);
		var sem = padrao("u:" + id, null);
		assertThat(status(obter("/api/eu", assinarMapa(sem)))).isEqualTo(401);
		var nulo = padrao("u:" + id, null);
		nulo.put("v", null);
		assertThat(status(obter("/api/eu", assinarMapa(nulo)))).isEqualTo(401);
		var segredo = assinar(CABECALHO, paraJson(padrao("u:" + id, 5L)), "segredo-do-passe-master-com-mais-de-32-bytes");
		assertThat(status(obter("/api/eu", segredo))).isEqualTo(401);
		var expirado = padrao("u:" + id, 5L);
		expirado.put("exp", agoraEpoch() - 5);
		assertThat(status(obter("/api/eu", assinarMapa(expirado)))).isEqualTo(401);
	}
}
