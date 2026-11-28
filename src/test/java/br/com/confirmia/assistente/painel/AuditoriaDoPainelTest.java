package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA05.13 (D10): toda escrita autenticada das rotas novas (inclusive os dois {@code testar}) grava uma linha em
 * {@code painel_auditoria} depois da resposta, com o status real e o alvo {@code {"id": N}} só com os ids do caminho; as
 * leituras não gravam; nunca o corpo. Igual ao middleware do Python (main.py:190-216, rotas.py:169-208).
 */
class AuditoriaDoPainelTest extends BaseDePainel {

	private record Linha(Object usuario, String login, String metodo, String rota, String alvo, long status) {
	}

	private List<Linha> linhas() {
		return auditoriaTodas().stream()
				.map(m -> new Linha(m.get("usuario_id"), (String) m.get("login"), (String) m.get("metodo"), (String) m.get("rota"),
						(String) m.get("alvo"), (Long) m.get("status")))
				.toList();
	}

	private static String alvo(long id) {
		return "{\"id\": " + id + "}";
	}

	@Test
	void ca05_13_cada_escrita_grava_metodo_rota_modelo_alvo_e_status_real() {
		String dono = tokenDoDono();
		var a = post("/api/agentes", dono, corpoDoAgente("Agente Teste", "prompt secreto"));
		long agente = inteiro(a, "id");
		put("/api/agentes/" + agente, dono, corpoDoAgente("Agente Teste", "outro prompt secreto"));
		var copia = semCorpo("POST", "/api/agentes/" + agente + "/duplicar", dono);
		apagar("/api/agentes/" + inteiro(copia, "id"), dono);
		var s = post("/api/servicos", dono, corpoDoServico("Servico Teste", "http://127.0.0.1:1/url-secreta"));
		long servico = inteiro(s, "id");
		put("/api/servicos/" + servico, dono, corpoDoServico("Servico Teste", "http://127.0.0.1:1/url-secreta-2"));
		json("POST", "/api/servicos/testar", dono, corpoDoServico("Form", "http://127.0.0.1:1/x"));
		semCorpo("POST", "/api/servicos/" + servico + "/testar", dono);
		apagar("/api/servicos/" + servico, dono);
		long copiaId = inteiro(copia, "id");
		assertThat(linhas()).containsExactly(
				new Linha(null, "equipe:dono", "POST", "/api/agentes", null, 201),
				new Linha(null, "equipe:dono", "PUT", "/api/agentes/{id}", alvo(agente), 200),
				new Linha(null, "equipe:dono", "POST", "/api/agentes/{id}/duplicar", alvo(agente), 201),
				new Linha(null, "equipe:dono", "DELETE", "/api/agentes/{id}", alvo(copiaId), 204),
				new Linha(null, "equipe:dono", "POST", "/api/servicos", null, 201),
				new Linha(null, "equipe:dono", "PUT", "/api/servicos/{id}", alvo(servico), 200),
				new Linha(null, "equipe:dono", "POST", "/api/servicos/testar", null, 200),
				new Linha(null, "equipe:dono", "POST", "/api/servicos/{id}/testar", alvo(servico), 200),
				new Linha(null, "equipe:dono", "DELETE", "/api/servicos/{id}", alvo(servico), 204));
		assertThat(auditoriaTodas()).allSatisfy(l -> assertThat(l.get("criado_em")).isEqualTo(agoraLocal()));
	}

	@Test
	void ca05_13_o_status_real_entra_inclusive_404_409_422_e_403() {
		String dono = tokenDoDono();
		long a = agente("Existente");
		post("/api/agentes", dono, corpoDoAgente("Existente", "p")); // 409
		post("/api/agentes", dono, corpoDoAgente("", "p")); // 422
		put("/api/agentes/987654", dono, corpoDoAgente("x", "p")); // 404
		put("/api/agentes/0", dono, corpoDoAgente("x", "p")); // 422 de caminho
		semCorpo("POST", "/api/agentes/987654/duplicar", dono); // 404
		apagar("/api/agentes/987654", dono); // 404
		semCorpo("POST", "/api/servicos/987654/testar", dono); // 404
		put("/api/servicos/987654", dono, corpoDoServico("x", "http://x")); // 404
		post("/api/servicos", dono, corpoDoServico("x", "ftp://x")); // 422
		long semPermissao = criarUsuario("so-ver", Map.of("agentes", "ver", "servicos", "ver"));
		apagar("/api/agentes/" + a, tokenDoUsuario(semPermissao)); // 403
		assertThat(linhas()).extracting(Linha::metodo, Linha::rota, Linha::alvo, Linha::status).containsExactly(
				org.assertj.core.groups.Tuple.tuple("POST", "/api/agentes", null, 409L),
				org.assertj.core.groups.Tuple.tuple("POST", "/api/agentes", null, 422L),
				org.assertj.core.groups.Tuple.tuple("PUT", "/api/agentes/{id}", alvo(987654), 404L),
				org.assertj.core.groups.Tuple.tuple("PUT", "/api/agentes/{id}", alvo(0), 422L),
				org.assertj.core.groups.Tuple.tuple("POST", "/api/agentes/{id}/duplicar", alvo(987654), 404L),
				org.assertj.core.groups.Tuple.tuple("DELETE", "/api/agentes/{id}", alvo(987654), 404L),
				org.assertj.core.groups.Tuple.tuple("POST", "/api/servicos/{id}/testar", alvo(987654), 404L),
				org.assertj.core.groups.Tuple.tuple("PUT", "/api/servicos/{id}", alvo(987654), 404L),
				org.assertj.core.groups.Tuple.tuple("POST", "/api/servicos", null, 422L),
				org.assertj.core.groups.Tuple.tuple("DELETE", "/api/agentes/{id}", alvo(a), 403L));
		assertThat(linhas().getLast().usuario()).isEqualTo(semPermissao);
		assertThat(linhas().getLast().login()).isEqualTo("so-ver");
	}

	@Test
	void ca05_13_o_usuario_com_editar_grava_o_proprio_id_e_login() {
		long editor = criarUsuario("ana", Map.of("agentes", "editar"));
		var r = post("/api/agentes", tokenDoUsuario(editor), corpoDoAgente("Agente Teste", "p"));
		assertThat(status(r)).isEqualTo(201);
		var l = linhas().getFirst();
		assertThat(l.usuario()).isEqualTo(editor);
		assertThat(l.login()).isEqualTo("ana");
		assertThat(l.alvo()).isNull();
	}

	@Test
	void ca05_13_id_que_nao_e_numero_nao_vira_alvo_e_a_rota_e_o_modelo() {
		String dono = tokenDoDono();
		semCorpo("POST", "/api/agentes/abc/duplicar", dono);
		semCorpo("POST", "/api/servicos/abc/testar", dono);
		assertThat(linhas()).extracting(Linha::status).containsExactly(422L, 422L);
		assertThat(linhas().get(0).alvo()).isNull();
		assertThat(linhas().get(0).rota()).isEqualTo("/api/agentes/{id}/duplicar");
		assertThat(linhas().get(1).rota()).isEqualTo("/api/servicos/{id}/testar");
	}

	@Test
	void ca05_13_o_testar_sem_salvar_e_sem_alvo_e_com_o_status_real_inclusive_422() {
		String dono = tokenDoDono();
		json("POST", "/api/servicos/testar", dono, "{}");
		json("POST", "/api/servicos/testar", dono, corpoDoServico("x", "http://10.0.0.5/x"));
		assertThat(linhas()).extracting(Linha::rota, Linha::alvo, Linha::status).containsExactly(
				org.assertj.core.groups.Tuple.tuple("/api/servicos/testar", null, 422L),
				org.assertj.core.groups.Tuple.tuple("/api/servicos/testar", null, 200L));
	}

	@Test
	void ca05_13_as_leituras_nao_gravam_nem_as_que_falham() {
		String dono = tokenDoDono();
		long a = agente("A");
		long s = servico("S");
		// controle: uma escrita ao lado É auditada
		assertThat(status(put("/api/agentes/" + a, dono, corpoDoAgente("A", "novo")))).isEqualTo(200);
		assertThat(linhas()).hasSize(1);
		PostgresDeTeste.comoDono("TRUNCATE painel_auditoria"); // a aplicação não apaga a auditoria (V28): limpa o dono
		for (String url : List.of("/api/status", "/api/opcoes", "/api/agentes", "/api/agentes/" + a, "/api/servicos",
				"/api/servicos/" + s)) {
			assertThat(status(obter(url, dono))).as(url).isEqualTo(200);
		}
		for (String url : List.of("/api/status", "/api/opcoes", "/api/docs", "/api/agentes", "/api/agentes/" + a,
				"/api/agentes/" + a + "/conversas", "/api/servicos", "/api/servicos/" + s, "/api/agentes/987654",
				"/api/servicos/987654", "/api/agentes/0", "/api/servicos/abc", "/api/agentes/987654/conversas")) {
			obter(url, dono);
		}
		obter("/api/agentes", usuario("sem-nada")); // 403
		assertThat(contar("SELECT count(*) FROM painel_auditoria")).isZero();
	}

	@Test
	void ca05_13_sem_sessao_ou_token_ruim_nao_grava_nem_com_corpo_invalido() {
		long a = agente("A");
		// controle: com token válido a mesma escrita É auditada (senão este teste passaria sem a rota existir)
		assertThat(status(put("/api/agentes/" + a, tokenDoDono(), corpoDoAgente("A", "controle")))).isEqualTo(200);
		assertThat(linhas()).hasSize(1);
		PostgresDeTeste.comoDono("TRUNCATE painel_auditoria"); // a aplicação não apaga a auditoria (V28): limpa o dono
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(java.time.Duration.ofSeconds(-10))), SEGREDO);
		for (String token : new String[]{null, "lixo", "a.b.c", expirado}) {
			post("/api/agentes", token, corpoDoAgente("x", "p"));
			json("POST", "/api/agentes", token, "{");
			put("/api/agentes/" + a, token, corpoDoAgente("x", "p"));
			apagar("/api/agentes/" + a, token);
			semCorpo("POST", "/api/agentes/" + a + "/duplicar", token);
			post("/api/servicos", token, corpoDoServico("x", "http://x"));
			semCorpo("POST", "/api/servicos/1/testar", token);
			json("POST", "/api/servicos/testar", token, corpoDoServico("x", "http://x"));
		}
		assertThat(contar("SELECT count(*) FROM painel_auditoria")).isZero();
		assertThat(contarAgentes()).isEqualTo(1);
		assertThat(linhaDoAgente(a)).containsEntry("system_prompt", "controle");
	}

	@Test
	void ca05_13_o_alvo_nunca_leva_o_corpo_nem_nome_prompt_url_ou_header() {
		String dono = tokenDoDono();
		long a = inteiro(post("/api/agentes", dono, mapa("nome", "NOME-SECRETO-XYZ", "system_prompt", "PROMPT-SECRETO-XYZ")), "id");
		put("/api/agentes/" + a, dono, mapa("nome", "NOME-SECRETO-XYZ", "system_prompt", "OUTRO-PROMPT-SECRETO"));
		post("/api/servicos", dono, mapa("nome", "SERVICO-SECRETO", "webhook_url", "http://127.0.0.1:1/URL-SECRETA", "headers",
				Map.of("Authorization", "Bearer HEADER-SECRETO")));
		json("POST", "/api/servicos/testar", dono, mapa("webhook_url", "http://127.0.0.1:1/URL-SECRETA-2", "headers",
				Map.of("Authorization", "Bearer HEADER-SECRETO-2")));
		String tudo = auditoriaTodas().toString();
		for (String proibido : List.of("NOME-SECRETO", "PROMPT-SECRETO", "SERVICO-SECRETO", "URL-SECRETA", "HEADER-SECRETO")) {
			assertThat(tudo).doesNotContain(proibido);
		}
		assertThat(tudo).doesNotContain(tokenDoDono());
		assertThat(linhas()).extracting(Linha::alvo).containsExactly(null, alvo(a), null, null);
	}

	@Test
	void ca05_13_falha_ao_gravar_a_auditoria_nao_muda_a_resposta() {
		long a = agente("A");
		PostgresDeTeste.tirarTabela("painel_auditoria");
		var r = put("/api/agentes/" + a, tokenDoDono(), corpoDoAgente("A", "Mesmo assim"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("system_prompt").asString()).isEqualTo("Mesmo assim");
	}

	@Test
	void ca05_13_dez_duplicacoes_simultaneas_gravam_uma_linha_cada_sem_table_is_locked() throws Exception {
		long a = agente("A");
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> semCorpo("POST", "/api/agentes/" + a + "/duplicar", tokenDoDono()));
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas).allSatisfy(r -> assertThat(status(r)).as(texto(r)).isEqualTo(201));
		assertThat(linhas()).hasSize(10).allSatisfy(x -> {
			assertThat(x.metodo()).isEqualTo("POST");
			assertThat(x.rota()).isEqualTo("/api/agentes/{id}/duplicar");
			assertThat(x.alvo()).isEqualTo(alvo(a));
			assertThat(x.status()).isEqualTo(201L);
		});
		assertThat(contar("SELECT count(*) FROM painel_auditoria WHERE status = 500")).isZero();
	}
}
