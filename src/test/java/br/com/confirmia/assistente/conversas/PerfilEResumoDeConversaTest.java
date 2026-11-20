package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA06.13: perfil e resumo. {@code GET /perfil} sem linha devolve {@code {jid, conteudo_md: "", atualizado_em: null}} (sem
 * {@code conversa_id}); {@code PUT /perfil} aceita vazio e faz upsert; {@code GET /resumo} devolve
 * {@code {jid, resumo, atualizado_em}}; {@code PUT /resumo} faz strip, recusa vazio e acima de 8000 pontos de código e
 * soma 1 na versão; {@code DELETE /resumo} dá 204 mesmo sem resumo antes. Portado de test_api.py (perfil),
 * test_painel_api.py (resumo) e test_spec29 (CA29.4/6).
 */
class PerfilEResumoDeConversaTest extends BaseDeConversas {

	private long a;
	private long b;

	@BeforeEach
	void conversas() {
		a = novaConversa(JID_A);
		b = novaConversa(JID_B);
	}

	private MvcResult gravarPerfil(long id, String json) {
		return json("PUT", url(id, "/perfil"), tokenDoDono(), json);
	}

	private MvcResult gravarResumo(long id, String json) {
		return json("PUT", url(id, "/resumo"), tokenDoDono(), json);
	}

	// --- perfil ---

	@Test
	void ca06_13_perfil_sem_linha_devolve_jid_conteudo_vazio_e_data_nula_sem_conversa_id() {
		var r = leitura(url(a, "/perfil"));
		var p = ok(r);
		assertThat(chaves(p)).containsExactly("jid", "conteudo_md", "atualizado_em");
		assertThat(p.get("jid").asString()).isEqualTo(JID_A);
		assertThat(p.get("conteudo_md").asString()).isEmpty();
		assertThat(p.get("atualizado_em").isNull()).isTrue();
		// port: test_perfil_vazio_e_gravar
	}

	@Test
	void ca06_13_perfil_com_linha_devolve_conversa_id_jid_conteudo_e_data() {
		perfilDe(a, "# Eu\nlinha");
		var p = ok(leitura(url(a, "/perfil")));
		assertThat(chaves(p)).containsExactly("conversa_id", "jid", "conteudo_md", "atualizado_em");
		assertThat(p.get("conversa_id").asLong()).isEqualTo(a);
		assertThat(p.get("jid").asString()).isEqualTo(JID_A);
		assertThat(p.get("conteudo_md").asString()).isEqualTo("# Eu\nlinha");
		assertThat(p.get("atualizado_em").asString()).isEqualTo("2026-10-01T08:00:00");
	}

	@Test
	void ca06_13_put_perfil_faz_upsert_devolve_a_linha_e_aceita_vazio_e_unicode() {
		var p = ok(gravarPerfil(a, "{\"conteudo_md\": \"# Eu\\nمرحبا 🎉\"}"));
		assertThat(chaves(p)).containsExactly("conversa_id", "jid", "conteudo_md", "atualizado_em");
		assertThat(p.get("conteudo_md").asString()).isEqualTo("# Eu\nمرحبا 🎉");
		assertThat(p.get("atualizado_em").asString()).isEqualTo(agoraLocal());
		relogio.avancar(java.time.Duration.ofMinutes(5));
		var vazio = ok(gravarPerfil(a, "{\"conteudo_md\": \"\"}"));
		assertThat(vazio.get("conteudo_md").asString()).isEmpty();
		assertThat(vazio.get("atualizado_em").asString()).isEqualTo(agoraLocal());
		assertThat(contar("SELECT count(*) FROM perfil WHERE conversa_id = " + a)).isEqualTo(1);
		// port: test_perfil_vazio_e_gravar
	}

	@Test
	void ca06_13_perfil_nao_faz_strip_e_guarda_o_texto_como_veio() {
		var p = ok(gravarPerfil(a, "{\"conteudo_md\": \"  com espaços  \\n\"}"));
		assertThat(p.get("conteudo_md").asString()).isEqualTo("  com espaços  \n");
	}

	@Test
	void ca06_13_perfil_e_isolado_por_conversa() {
		gravarPerfil(a, "{\"conteudo_md\": \"segredo de A\"}");
		var deB = ok(leitura(url(b, "/perfil")));
		assertThat(deB.get("conteudo_md").asString()).isEmpty();
		assertThat(texto(leitura(url(b, "/perfil")))).doesNotContain("segredo de A");
		// port: test_perfil_isolado
	}

	@Test
	void ca06_13_put_perfil_com_corpo_invalido_da_422_e_surrogate_solto_da_422_sem_gravar() {
		espera422(gravarPerfil(a, "{}"), "missing", "Field required", "body", "conteudo_md");
		espera422(gravarPerfil(a, "{\"conteudo_md\": null}"), "string_type", "Input should be a valid string", "body",
				"conteudo_md");
		espera422(gravarPerfil(a, "{\"conteudo_md\": 5}"), "string_type", "Input should be a valid string", "body",
				"conteudo_md");
		var r = gravarPerfil(a, "{\"conteudo_md\": \"\\ud800\"}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(contar("SELECT count(*) FROM perfil")).isZero();
		// port: test_surrogate_solto_em_campo_de_texto_nao_da_500 (perfil)
	}

	@Test
	void ca06_13_perfil_conversa_inexistente_404_e_o_422_do_corpo_vem_antes() {
		espera(leitura(url(987654, "/perfil")), 404, NAO_ENCONTRADA);
		espera(gravarPerfil(987654, "{\"conteudo_md\": \"x\"}"), 404, NAO_ENCONTRADA);
		espera422(gravarPerfil(987654, "{}"), "missing", "Field required", "body", "conteudo_md");
	}

	// --- resumo ---

	@Test
	void ca06_13_get_resumo_sem_resumo_devolve_vazio_e_data_nula() {
		var r = ok(leitura(url(a, "/resumo")));
		assertThat(chaves(r)).containsExactly("jid", "resumo", "atualizado_em");
		assertThat(r.get("jid").asString()).isEqualTo(JID_A);
		assertThat(r.get("resumo").asString()).isEmpty();
		assertThat(r.get("atualizado_em").isNull()).isTrue();
	}

	@Test
	void ca06_13_get_resumo_com_resumo_devolve_o_texto_e_a_data() {
		sql("UPDATE conversa SET resumo = 'texto do resumo', resumo_atualizado_em = '2026-10-01T08:00:00' WHERE id = ?", a);
		var r = ok(leitura(url(a, "/resumo")));
		assertThat(r.get("resumo").asString()).isEqualTo("texto do resumo");
		assertThat(r.get("atualizado_em").asString()).isEqualTo("2026-10-01T08:00:00");
	}

	@Test
	void ca06_13_put_resumo_faz_strip_grava_data_e_versao_mais_um_e_devolve_o_formato_do_get() {
		sql("UPDATE conversa SET resumo_versao = 2 WHERE id = ?", a);
		var r = ok(gravarResumo(a, "{\"resumo\": \"  Falou do pedido  \"}"));
		assertThat(chaves(r)).containsExactly("jid", "resumo", "atualizado_em");
		assertThat(r.get("resumo").asString()).isEqualTo("Falou do pedido");
		assertThat(r.get("atualizado_em").asString()).isEqualTo(agoraLocal());
		assertThat(conversaNoBanco(a)).containsEntry("resumo", "Falou do pedido")
			.containsEntry("resumo_atualizado_em", agoraLocal()).containsEntry("resumo_versao", 3L);
	}

	@Test
	void ca06_13_put_resumo_nao_mexe_na_janela_nem_no_contexto_e_o_detalhe_continua_sem_o_texto() {
		sql("UPDATE conversa SET janela_desde_id = 5, contexto_desde_id = 7 WHERE id = ?", a);
		ok(gravarResumo(a, "{\"resumo\": \"x\"}"));
		assertThat(conversaNoBanco(a)).containsEntry("janela_desde_id", 5L).containsEntry("contexto_desde_id", 7L);
		var detalhe = leitura(url(a));
		assertThat(texto(detalhe)).doesNotContain("\"resumo\"");
		assertThat(texto(leitura("/api/conversas"))).doesNotContain("\"resumo\"");
	}

	@ParameterizedTest(name = "resumo [{0}]")
	@ValueSource(strings = { "", "   ", "\\n\\t", "\\u3000" })
	void ca06_13_put_resumo_vazio_ou_so_espacos_da_422_string_too_short(String resumo) {
		sql("UPDATE conversa SET resumo = 'antigo', resumo_versao = 1 WHERE id = ?", a);
		espera422(gravarResumo(a, "{\"resumo\": \"" + resumo + "\"}"), "string_too_short",
				"String should have at least 1 character", "body", "resumo");
		assertThat(conversaNoBanco(a)).containsEntry("resumo", "antigo").containsEntry("resumo_versao", 1L);
	}

	@Test
	void ca06_13_resumo_com_8001_pontos_de_codigo_da_422_e_8000_emojis_passam() {
		espera422(gravarResumo(a, "{\"resumo\": \"" + "a".repeat(8001) + "\"}"), "string_too_long",
				"String should have at most 8000 characters", "body", "resumo");
		espera422(gravarResumo(a, "{\"resumo\": \"" + "🎉".repeat(8001) + "\"}"), "string_too_long",
				"String should have at most 8000 characters", "body", "resumo");
		var ok8000 = ok(gravarResumo(a, "{\"resumo\": \"" + "🎉".repeat(8000) + "\"}"));
		assertThat(ok8000.get("resumo").asString().codePointCount(0, ok8000.get("resumo").asString().length())).isEqualTo(8000);
		var ok8000a = ok(gravarResumo(a, "{\"resumo\": \"" + "a".repeat(8000) + "\"}"));
		assertThat(ok8000a.get("resumo").asString()).hasSize(8000);
	}

	@Test
	void ca06_13_o_limite_de_8000_conta_depois_do_strip() {
		var r = ok(gravarResumo(a, "{\"resumo\": \"  " + "a".repeat(8000) + "  \"}"));
		assertThat(r.get("resumo").asString()).hasSize(8000);
	}

	@Test
	void ca06_13_resumo_ausente_nulo_tipo_errado_e_surrogate_solto_dao_422() {
		espera422(gravarResumo(a, "{}"), "missing", "Field required", "body", "resumo");
		espera422(gravarResumo(a, "{\"resumo\": null}"), "string_type", "Input should be a valid string", "body", "resumo");
		espera422(gravarResumo(a, "{\"resumo\": 5}"), "string_type", "Input should be a valid string", "body", "resumo");
		espera422(gravarResumo(a, "{\"resumo\": \"\\ud800\"}"), "string_unicode",
				"Input should be a valid string, unable to parse raw data as a unicode string", "body", "resumo");
		assertThat(conversaNoBanco(a)).containsEntry("resumo_versao", 0L);
	}

	@Test
	void ca06_13_delete_resumo_da_204_deixa_resumo_e_data_nulos_e_soma_1_na_versao() {
		sql("UPDATE conversa SET resumo = 'x', resumo_atualizado_em = '2026-10-01T08:00:00', resumo_versao = 2 WHERE id = ?", a);
		var r = apagar(url(a, "/resumo"), tokenDoDono());
		assertThat(status(r)).isEqualTo(204);
		assertThat(texto(r)).isEmpty();
		assertThat(conversaNoBanco(a)).containsEntry("resumo", null).containsEntry("resumo_atualizado_em", null)
			.containsEntry("resumo_versao", 3L);
		var get = ok(leitura(url(a, "/resumo")));
		assertThat(get.get("resumo").asString()).isEmpty();
		assertThat(get.get("atualizado_em").isNull()).isTrue();
	}

	@Test
	void ca06_13_delete_resumo_sem_resumo_antes_da_204_e_soma_a_versao_do_mesmo_jeito() {
		assertThat(status(apagar(url(a, "/resumo"), tokenDoDono()))).isEqualTo(204);
		assertThat(status(apagar(url(a, "/resumo"), tokenDoDono()))).isEqualTo(204);
		assertThat(conversaNoBanco(a)).containsEntry("resumo_versao", 2L);
	}

	@Test
	void ca06_13_resumo_e_isolado_por_conversa() {
		sql("UPDATE conversa SET resumo = 'resumo secreto de B' WHERE id = ?", b);
		assertThat(status(gravarResumo(a, "{\"resumo\": \"de A\"}"))).isEqualTo(200);
		assertThat(status(apagar(url(a, "/resumo"), tokenDoDono()))).isEqualTo(204);
		assertThat(conversaNoBanco(a)).containsEntry("resumo_versao", 2L);
		assertThat(conversaNoBanco(b)).containsEntry("resumo", "resumo secreto de B").containsEntry("resumo_versao", 0L);
		assertThat(texto(leitura(url(a, "/resumo")))).doesNotContain("resumo secreto de B");
	}

	@Test
	void ca06_13_resumo_conversa_inexistente_da_404_e_sem_token_da_401() {
		espera(leitura(url(987654, "/resumo")), 404, NAO_ENCONTRADA);
		espera(gravarResumo(987654, "{\"resumo\": \"x\"}"), 404, NAO_ENCONTRADA);
		espera(apagar(url(987654, "/resumo"), tokenDoDono()), 404, NAO_ENCONTRADA);
		espera(obter(url(a, "/resumo"), null), 401, AUSENTE);
		espera(json("PUT", url(a, "/resumo"), null, "{\"resumo\": \"x\"}"), 401, AUSENTE);
		espera(apagar(url(a, "/resumo"), null), 401, AUSENTE);
		espera(obter(url(a, "/perfil"), null), 401, AUSENTE);
		assertThat(conversaNoBanco(a)).containsEntry("resumo_versao", 0L);
	}

	@Test
	void ca06_13_perfil_e_resumo_auditam_as_escritas_com_alvo_id_e_as_leituras_nao() {
		gravarPerfil(a, "{\"conteudo_md\": \"x\"}");
		gravarResumo(a, "{\"resumo\": \"x\"}");
		apagar(url(a, "/resumo"), tokenDoDono());
		leitura(url(a, "/perfil"));
		leitura(url(a, "/resumo"));
		var l = auditoriaTodas();
		assertThat(l).extracting(m -> m.get("metodo") + " " + m.get("rota") + " " + m.get("status")).containsExactly(
				"PUT /api/conversas/{id}/perfil 200", "PUT /api/conversas/{id}/resumo 200",
				"DELETE /api/conversas/{id}/resumo 204");
		assertThat(l).allSatisfy(m -> assertThat(m.get("alvo")).isEqualTo("{\"id\": " + a + "}"));
	}
}
