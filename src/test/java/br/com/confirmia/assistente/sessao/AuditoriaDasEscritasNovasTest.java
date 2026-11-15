package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** CA04.14: o que o Python grava (e não grava) para login, renovar, senha e usuários, com o status real. */
class AuditoriaDasEscritasNovasTest extends BaseDeSessao {

	private static List<Object> resumo(Map<String, Object> l) {
		return List.of(String.valueOf(l.get("usuario_id")), l.get("login"), l.get("metodo"), l.get("rota"),
				String.valueOf(l.get("alvo")), l.get("status"));
	}

	@Test
	void ca04_14_login_nunca_vira_linha_qualquer_que_seja_o_status() {
		// port: test_ca13_9_leitura_e_escrita_sem_sessao_nao_viram_linha
		usuarioDoPython(LOGIN);
		assertThat(status(entrarComoDono(adminPassword, ip(1)))).isEqualTo(200);
		entrarComoDono("errada");
		entrarComoDono(adminPassword, ip(2));
		entrar(LOGIN, SENHA, ip(3));
		entrar(LOGIN, "errada", ip(4));
		json("POST", "/api/auth/login", null, "{");
		for (int i = 0; i < 6; i++) {
			entrarComoDono("errada", ip(9));
		}
		assertThat(auditoriaTodas()).isEmpty();
	}

	@Test
	void ca04_14_escrita_sem_sessao_ou_com_token_ruim_nao_vira_linha() {
		assertThat(status(json("POST", "/api/usuarios", null, "{}"))).isEqualTo(401);
		json("POST", "/api/usuarios", "lixo", "{}");
		json("PUT", "/api/usuarios/1", "lixo", "{");
		semCorpo("POST", "/api/auth/renovar", "lixo");
		json("POST", "/api/auth/senha", null, "{}");
		assertThat(auditoriaTodas()).isEmpty();
	}

	@Test
	void ca04_14_troca_de_senha_vira_linha_sem_alvo_com_o_status_real_inclusive_422_e_429() {
		// port: test_ca13_9_troca_de_senha_vira_linha_sem_a_senha
		var p = prontoPelaApi(LOGIN, Map.of());
		int antes = auditoriaTodas().size();
		json("POST", "/api/auth/senha", p.token(), mapa("senha_atual", "errada-errada", "senha_nova", SENHA_OUTRA));
		json("POST", "/api/auth/senha", p.token(), mapa("senha_atual", p.senha(), "senha_nova", "curta"));
		json("POST", "/api/auth/senha", p.token(), "{}");
		for (int i = 0; i < LIMITE; i++) {
			json("POST", "/api/auth/senha", p.token(), mapa("senha_atual", "errada-errada", "senha_nova", SENHA_OUTRA));
		}
		var novas = auditoriaTodas().subList(antes, auditoriaTodas().size());
		assertThat(novas).allSatisfy(l -> {
			assertThat(l.get("usuario_id")).isEqualTo(p.id());
			assertThat(l.get("login")).isEqualTo(LIMITE_LOGIN());
			assertThat(l.get("rota")).isEqualTo("/api/auth/senha");
			assertThat(l.get("alvo")).isNull();
		});
		assertThat(novas.stream().map(l -> l.get("status")).toList()).containsExactly(422L, 422L, 422L, 422L, 422L, 422L,
				422L, 429L);
		// a troca bem-sucedida do prontoPelaApi também ficou (200)
		assertThat(auditoriaTodas().stream().filter(l -> "/api/auth/senha".equals(l.get("rota")) && Long.valueOf(200)
			.equals(l.get("status"))).count()).isEqualTo(1);
	}

	private String LIMITE_LOGIN() {
		return LOGIN;
	}

	@Test
	void ca04_14_dono_na_troca_de_senha_409_vira_linha_master() {
		json("POST", "/api/auth/senha", tokenDoDonoComIat(), mapa("senha_atual", "x", "senha_nova", SENHA_NOVA));
		assertThat(auditoriaTodas()).hasSize(1);
		var l = auditoriaTodas().get(0);
		assertThat(resumo(l)).containsExactly("null", "master", "POST", "/api/auth/senha", "null", 409L);
	}

	@Test
	void ca04_14_renovar_nunca_vira_linha() {
		assertThat(status(semCorpo("POST", "/api/auth/renovar", tokenDoDonoComIat()))).isEqualTo(200);
		assertThat(auditoriaTodas()).isEmpty();
	}

	@Test
	void ca04_14_escritas_de_usuarios_do_dono_com_alvo_e_status_real() {
		// port: test_ca13_9_escritas_do_master_e_do_usuario_viram_linhas_sem_corpo_nem_jid
		String dono = tokenDoDono();
		var criado = json("POST", "/api/usuarios", dono, mapa("login", "corpo-secreto-do-pedido", "nome", "N"));
		assertThat(status(criado)).isEqualTo(201);
		long id = corpo(criado).get("id").asLong();
		json("PUT", "/api/usuarios/" + id, dono, mapa("nome", "corpo-do-master"));
		semCorpo("POST", "/api/usuarios/" + id + "/senha", dono);
		semCorpo("DELETE", "/api/usuarios/" + id, dono);
		json("PUT", "/api/usuarios/999", dono, mapa("nome", "x"));
		semCorpo("DELETE", "/api/usuarios/999", dono);
		json("POST", "/api/usuarios", dono, "{}");
		var l = auditoriaTodas();
		assertThat(l.stream().map(AuditoriaDasEscritasNovasTest::resumo).toList()).containsExactly(
				List.of("null", "master", "POST", "/api/usuarios", "null", 201L),
				List.of("null", "master", "PUT", "/api/usuarios/{id}", "{\"id\": " + id + "}", 200L),
				List.of("null", "master", "POST", "/api/usuarios/{id}/senha", "{\"id\": " + id + "}", 200L),
				List.of("null", "master", "DELETE", "/api/usuarios/{id}", "{\"id\": " + id + "}", 204L),
				List.of("null", "master", "PUT", "/api/usuarios/{id}", "{\"id\": 999}", 404L),
				List.of("null", "master", "DELETE", "/api/usuarios/{id}", "{\"id\": 999}", 404L),
				List.of("null", "master", "POST", "/api/usuarios", "null", 422L));
		assertThat(l.toString()).doesNotContain("corpo-secreto").doesNotContain("corpo-do-master");
		assertThat(l.stream().allMatch(x -> agoraLocal().equals(x.get("criado_em")))).isTrue();
	}

	@Test
	void ca04_14_403_do_nao_dono_vira_linha_do_usuario() {
		// port: test_ver_em_atendimento_config_tentando_o_put_direto (linha do 403)
		long id = criarUsuario("gestor", Map.of("numeros", "editar"));
		json("PUT", "/api/usuarios/" + id, tokenDoUsuarioComIat(id, 1), mapa("ativo", false));
		semCorpo("GET", "/api/usuarios", tokenDoUsuarioComIat(id, 1));
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(resumo(l.get(0))).containsExactly(String.valueOf(id), "gestor", "PUT", "/api/usuarios/{id}",
				"{\"id\": " + id + "}", 403L);
	}

	@Test
	void ca04_14_id_invalido_no_caminho_da_422_e_so_id_numerico_vai_no_alvo() {
		String dono = tokenDoDono();
		semCorpo("DELETE", "/api/usuarios/0", dono);
		semCorpo("DELETE", "/api/usuarios/abc", dono);
		semCorpo("DELETE", "/api/usuarios/18446744073709551616", dono);
		var l = auditoriaTodas();
		assertThat(l.stream().map(x -> x.get("status")).toList()).containsExactly(422L, 422L, 422L);
		assertThat(l.stream().map(x -> String.valueOf(x.get("alvo"))).toList()).containsExactly("{\"id\": 0}", "null",
				"null");
	}

	@Test
	void ca04_14_corpo_json_invalido_com_token_valido_vira_linha_422_e_sem_token_nao() {
		// port: test_volta1_corpo_nao_json_com_token_que_nao_vale_nao_vira_linha_e_responde_igual
		var invalido = json("POST", "/api/usuarios", "lixo", "{");
		assertThat(status(invalido)).isEqualTo(422);
		assertThat(auditoriaTodas()).isEmpty();
		var valido = json("POST", "/api/usuarios", tokenDoDono(), "{");
		assertThat(status(valido)).isEqualTo(422);
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(resumo(l.get(0))).containsExactly("null", "master", "POST", "/api/usuarios", "null", 422L);
	}

	@Test
	void ca04_14_token_de_usuario_inativo_ou_excluido_nao_vira_linha() {
		long inativo = criarUsuario("inativo", Map.of(), 1, 0, 0);
		long gone = criarUsuario("gone", Map.of());
		String tokenGone = tokenDoUsuarioComIat(gone, 1);
		jdbc.sql("DELETE FROM painel_usuario WHERE id = ?").param(gone).update();
		assertThat(status(json("POST", "/api/usuarios", tokenGone, "{}"))).isEqualTo(401);
		json("POST", "/api/usuarios", tokenDoUsuarioComIat(inativo, 1), "{");
		json("POST", "/api/usuarios", tokenGone, "{");
		assertThat(auditoriaTodas()).isEmpty();
	}

	@Test
	void ca04_14_falha_ao_gravar_a_auditoria_nao_muda_a_resposta() {
		// port: test_ca13_9_falha_ao_gravar_a_auditoria_nao_muda_a_resposta (sem mock: a tabela some)
		jdbc.sql("DROP TABLE painel_auditoria").update();
		try {
			var r = json("POST", "/api/usuarios", tokenDoDono(), mapa("login", "fulano", "nome", "F"));
			assertThat(status(r)).isEqualTo(201);
			assertThat(corpo(r).get("login").asString()).isEqualTo("fulano");
			assertThat(status(json("POST", "/api/usuarios", tokenDoDono(), "{}"))).isEqualTo(422);
			assertThat(status(semCorpo("DELETE", "/api/usuarios/999999", tokenDoDono()))).isEqualTo(404);
		}
		finally {
			jdbc.sql("CREATE TABLE painel_auditoria (id INTEGER PRIMARY KEY, usuario_id INTEGER, login TEXT NOT NULL, "
					+ "metodo TEXT NOT NULL, rota TEXT NOT NULL, alvo TEXT, status INTEGER NOT NULL, criado_em TEXT NOT NULL)")
				.update();
		}
	}
}
