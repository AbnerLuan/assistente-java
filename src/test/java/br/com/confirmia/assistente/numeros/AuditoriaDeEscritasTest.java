package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA02.13 (D5): todo POST/PUT/PATCH/DELETE autenticado grava uma linha em painel_auditoria depois da resposta, com o
 * status real; a rota é o modelo e o alvo é {"id": N} só com os ids do caminho. Igual ao middleware do Python
 * (main.py:190-216, rotas.py:169-208).
 */
class AuditoriaDeEscritasTest extends NumerosComEvolution {

	private record Linha(Object usuario, String login, String metodo, String rota, String alvo, long status) {
	}

	private List<Linha> linhas() {
		return auditoriaDeNumeros().stream()
				.map(m -> new Linha(m.get("usuario_id"), (String) m.get("login"), (String) m.get("metodo"),
						(String) m.get("rota"), (String) m.get("alvo"), (Long) m.get("status")))
				.toList();
	}

	@Test
	void ca02_13_cada_escrita_autenticada_grava_metodo_rota_modelo_alvo_e_status() {
		evo.instancia("b", "open", JID_DO_BOT);
		long id = idCriado(cadastrar("b", "B"));
		patch(id, corpoJson("apelido", "Novo"));
		sincronizar(id);
		desconectar(id);
		delete(id);
		String alvo = "{\"id\": " + id + "}";
		assertThat(linhas()).containsExactly(
				new Linha(null, "equipe:dono", "POST", "/api/numeros", null, 201),
				new Linha(null, "equipe:dono", "PATCH", "/api/numeros/{id}", alvo, 200),
				new Linha(null, "equipe:dono", "POST", "/api/numeros/{id}/sincronizar-webhook", alvo, 200),
				new Linha(null, "equipe:dono", "POST", "/api/numeros/{id}/desconectar", alvo, 200),
				new Linha(null, "equipe:dono", "DELETE", "/api/numeros/{id}", alvo, 200));
		assertThat(auditoriaDeNumeros()).allSatisfy(l -> assertThat(l.get("criado_em")).isEqualTo("2026-10-12T10:00:00"));
	}

	@Test
	void ca02_13_o_alvo_nunca_leva_o_corpo_nem_a_instancia_nem_segredo() {
		long id = idCriado(cadastrar("instancia-secreta", "APELIDO-SECRETO-XYZ"));
		patch(id, corpoJson("apelido", "OUTRO-APELIDO-SECRETO", "bot_lid", "99887766"));
		sincronizar(id);
		String tudo = auditoriaDeNumeros().toString();
		for (String proibido : List.of("instancia-secreta", "APELIDO-SECRETO", "OUTRO-APELIDO", "99887766",
				SEGREDO_DO_WEBHOOK, EvolutionFalsa.CHAVE, EvolutionFalsa.HASH)) {
			assertThat(tudo).doesNotContain(proibido);
		}
		assertThat(tudo).doesNotContain(tokenDoDono());
		assertThat(linhas()).extracting(Linha::alvo).containsExactly(null, "{\"id\": " + id + "}",
				"{\"id\": " + id + "}");
	}

	@Test
	void ca02_13_o_status_real_entra_inclusive_409_422_404_502_e_403() {
		long id = semearNumero("b");
		evo.instancia("b", "open", null);
		cadastrar("teste", "dup"); // 409
		post("/api/numeros", corpoJson("instancia", "Maiuscula", "apelido", "A")); // 422
		patch(987654, corpoJson("apelido", "x")); // 404
		patch(0, "{}"); // 422 de caminho
		evo.falhar("webhook", "500");
		sincronizar(id); // 502
		long semPermissao = criarUsuario("so-ver", Map.of("numeros", "ver"));
		enviar("DELETE", "/api/numeros/" + id, tokenDoUsuario(semPermissao), null); // 403
		var l = linhas();
		assertThat(l).extracting(Linha::metodo, Linha::rota, Linha::alvo, Linha::status).containsExactly(
				org.assertj.core.groups.Tuple.tuple("POST", "/api/numeros", null, 409L),
				org.assertj.core.groups.Tuple.tuple("POST", "/api/numeros", null, 422L),
				org.assertj.core.groups.Tuple.tuple("PATCH", "/api/numeros/{id}", "{\"id\": 987654}", 404L),
				org.assertj.core.groups.Tuple.tuple("PATCH", "/api/numeros/{id}", "{\"id\": 0}", 422L),
				org.assertj.core.groups.Tuple.tuple("POST", "/api/numeros/{id}/sincronizar-webhook",
						"{\"id\": " + id + "}", 502L),
				org.assertj.core.groups.Tuple.tuple("DELETE", "/api/numeros/{id}", "{\"id\": " + id + "}", 403L));
		assertThat(l.getLast().usuario()).isEqualTo(semPermissao);
		assertThat(l.getLast().login()).isEqualTo("so-ver");
		// o 403 do Python também é auditado: conferir_permissao marca o escopo antes de recusar (spec 13, CA13.9)
	}

	@Test
	void ca02_13_id_que_nao_e_numero_nao_vira_alvo() {
		patch(0, "{}");
		enviar("PATCH", "/api/numeros/abc", tokenDoDono(), "{}");
		assertThat(linhas()).extracting(Linha::status).containsExactly(422L, 422L);
		assertThat(linhas().get(0).alvo()).isEqualTo("{\"id\": 0}");
		assertThat(linhas().get(1).alvo()).isNull();
		assertThat(linhas().get(1).rota()).isEqualTo("/api/numeros/{id}");
	}

	@Test
	void ca02_13_o_status_500_tambem_e_auditado() {
		PostgresDeTeste.tirarTabela("numero"); // qualquer acesso a número estoura: erro não tratado
		int status = statusOuErro500("PATCH", "/api/numeros/1", tokenDoDono(), corpoJson("apelido", "x"));
		assertThat(status).isEqualTo(500);
		var l = linhas();
		assertThat(l).hasSize(1);
		assertThat(l.getFirst().metodo()).isEqualTo("PATCH");
		assertThat(l.getFirst().rota()).isEqualTo("/api/numeros/{id}");
		assertThat(l.getFirst().alvo()).isEqualTo("{\"id\": 1}");
		assertThat(l.getFirst().status()).isEqualTo(500L);
	}

	@Test
	void ca02_13_sem_token_ou_com_token_invalido_nenhuma_linha_mesmo_com_corpo_invalido() {
		long id = semearNumero("b");
		// controle: com token válido a mesma escrita É auditada (senão este teste passaria sem a rota existir)
		assertThat(status(patch(id, corpoJson("apelido", "controle")))).isEqualTo(200);
		assertThat(auditoriaDeNumeros()).hasSize(1);
		PostgresDeTeste.comoDono("TRUNCATE painel_auditoria"); // a aplicação não apaga a auditoria (V28): limpa o dono
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-10))), SEGREDO);
		for (String token : new String[]{null, "lixo", "a.b.c", expirado}) {
			enviar("POST", "/api/numeros", token, corpoJson("instancia", "b", "apelido", "A"));
			enviar("POST", "/api/numeros", token, corpoJson("instancia", "INVALIDA", "apelido", ""));
			enviar("PATCH", "/api/numeros/" + id, token, corpoJson("principal", true));
			enviar("DELETE", "/api/numeros/" + id, token, null);
			enviar("POST", "/api/numeros/" + id + "/sincronizar-webhook", token, null);
			enviar("POST", "/api/numeros/" + id + "/desconectar", token, null);
		}
		assertThat(auditoriaDeNumeros()).isEmpty();
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria").query(Integer.class).single()).isZero();
		// port: test_ca13_9_leitura_e_escrita_sem_sessao_nao_viram_linha
	}

	@Test
	void ca02_13_usuario_sem_sessao_valida_inativo_ou_versao_velha_tambem_nao_grava() {
		long id = semearNumero("b");
		long inativo = criarUsuario("inativo", Map.of("numeros", "editar"), 1, 0, 0);
		long versaoVelha = criarUsuario("velho", Map.of("numeros", "editar"), 2, 1, 0);
		long bom = criarUsuario("bom", Map.of("numeros", "editar"));
		// controle: o usuário válido É auditado
		assertThat(status(enviar("PATCH", "/api/numeros/" + id, tokenDoUsuario(bom), corpoJson("apelido", "ok"))))
				.isEqualTo(200);
		assertThat(auditoriaDeNumeros()).hasSize(1);
		PostgresDeTeste.comoDono("TRUNCATE painel_auditoria"); // a aplicação não apaga a auditoria (V28): limpa o dono
		enviar("PATCH", "/api/numeros/" + id, tokenDoUsuario(inativo), corpoJson("apelido", "x"));
		enviar("PATCH", "/api/numeros/" + id, tokenDoUsuario(versaoVelha, 1), corpoJson("apelido", "x"));
		assertThat(auditoriaDeNumeros()).isEmpty();
	}

	@Test
	void ca02_13_os_gets_inclusive_o_status_nao_gravam() {
		long id = semearNumero("b");
		evo.instancia("b", "open", JID_DO_BOT);
		// controle: uma escrita ao lado É auditada
		assertThat(status(patch(id, corpoJson("apelido", "controle")))).isEqualTo(200);
		assertThat(auditoriaDeNumeros()).hasSize(1);
		PostgresDeTeste.comoDono("TRUNCATE painel_auditoria"); // a aplicação não apaga a auditoria (V28): limpa o dono
		assertThat(status(get("/api/numeros"))).isEqualTo(200);
		assertThat(status(consultarStatus(id))).isEqualTo(200);
		evo.falhar("state", "500");
		consultarStatus(id); // 502
		consultarStatus(987654); // 404
		get("/api/numeros/0/status"); // 422
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria").query(Integer.class).single()).isZero();
	}

	@Test
	void ca02_13_a_linha_do_usuario_leva_o_id_e_o_login_dele() {
		long editor = criarUsuario("ana", Map.of("numeros", "editar"));
		var r = enviar("POST", "/api/numeros", tokenDoUsuario(editor), corpoJson("instancia", "b", "apelido", "B"));
		assertThat(status(r)).isEqualTo(201);
		var l = linhas().getFirst();
		assertThat(l.usuario()).isEqualTo(editor);
		assertThat(l.login()).isEqualTo("ana");
		assertThat(l.alvo()).isNull();
	}

	@Test
	void ca02_13_falha_ao_gravar_a_auditoria_nao_muda_a_resposta() {
		long id = semearNumero("b");
		PostgresDeTeste.tirarTabela("painel_auditoria");
		var r = patch(id, corpoJson("apelido", "Mesmo assim"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("apelido").asString()).isEqualTo("Mesmo assim");
		// port: test_ca13_9_falha_ao_gravar_a_auditoria_nao_muda_a_resposta
	}

	@RepeatedTest(3)
	void ca02_13_vinte_patch_simultaneos_gravam_uma_linha_cada_sem_table_is_locked() throws Exception {
		long id = semearNumero("b");
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 20; i++) {
			String apelido = "n" + i;
			tarefas.add(() -> patch(id, corpoJson("apelido", apelido)));
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas).allSatisfy(r -> assertThat(status(r)).as(texto(r)).isEqualTo(200));
		var l = linhas();
		assertThat(l).hasSize(20);
		assertThat(l).allSatisfy(x -> {
			assertThat(x.metodo()).isEqualTo("PATCH");
			assertThat(x.rota()).isEqualTo("/api/numeros/{id}");
			assertThat(x.alvo()).isEqualTo("{\"id\": " + id + "}");
			assertThat(x.status()).isEqualTo(200L);
		});
		assertThat((String) linha(id).get("apelido")).matches("n\\d+");
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE status = 500").query(Integer.class).single())
				.isZero();
	}

	@Test
	void ca02_13_vinte_cadastros_simultaneos_de_instancias_diferentes_gravam_uma_linha_cada() throws Exception {
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 20; i++) {
			String inst = "c" + i;
			tarefas.add(() -> cadastrar(inst, inst));
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas).allSatisfy(r -> assertThat(status(r)).isEqualTo(201));
		assertThat(linhas()).hasSize(20).allSatisfy(x -> {
			assertThat(x.rota()).isEqualTo("/api/numeros");
			assertThat(x.alvo()).isNull();
			assertThat(x.status()).isEqualTo(201L);
		});
		assertThat(contarNumeros()).isEqualTo(21);
	}
}
