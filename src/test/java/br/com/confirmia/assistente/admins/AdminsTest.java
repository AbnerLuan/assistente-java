package br.com.confirmia.assistente.admins;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.conversas.BaseDeConversas;

/**
 * CA06.15 no PESSOAL: {@code GET}/{@code POST /api/admins} e {@code DELETE /api/admins/{jid}}. {@code GET} lista por
 * {@code criado_em}; {@code POST} normaliza o jid, recusa grupo (422 {@code Admin é uma pessoa, não um grupo}), faz
 * {@code INSERT OR IGNORE} e dá 201 sempre; {@code DELETE} normaliza e dá 204 ou 404 {@code Admin não encontrado}.
 * Portado de test_api.py (test_admins). O ATENDIMENTO (403 para usuário) fica em {@link
 * br.com.confirmia.assistente.conversas.ConversasNoAtendimentoTest}.
 */
class AdminsTest extends BaseDeConversas {

	private static final String PESSOA = "5521977770000@s.whatsapp.net";

	private MvcResult adicionar(String json) {
		return json("POST", "/api/admins", tokenDoDono(), json);
	}

	private void admin(String jid, String criadoEm) {
		sql("INSERT INTO admin (jid, criado_em) VALUES (?, ?)", jid, criadoEm);
	}

	@Test
	void ca06_15_get_lista_por_criado_em_com_jid_e_criado_em() {
		admin(JID_B, "2026-10-02T09:00:00");
		admin(JID_A, "2026-10-01T09:00:00");
		admin(JID_C, "2026-10-03T09:00:00");
		var lista = ok(leitura("/api/admins"));
		assertThat(jidsDe(lista)).containsExactly(JID_A, JID_B, JID_C);
		assertThat(chaves(lista.get(0))).containsExactly("jid", "criado_em");
		assertThat(lista.get(0).get("criado_em").asString()).isEqualTo("2026-10-01T09:00:00");
	}

	@Test
	void ca06_15_get_sem_admins_devolve_lista_vazia() {
		var r = leitura("/api/admins");
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("[]");
	}

	@Test
	void ca06_15_post_so_com_digitos_grava_o_jid_completo_e_da_201_com_a_linha() {
		var r = adicionar("{\"jid\": \"5521977770000\"}");
		var a = ok(r, 201);
		assertThat(chaves(a)).containsExactly("jid", "criado_em");
		assertThat(a.get("jid").asString()).isEqualTo(PESSOA);
		assertThat(a.get("criado_em").asString()).isEqualTo(agoraLocal());
		assertThat(contar("SELECT count(*) FROM admin")).isEqualTo(1);
		// port: test_admins
	}

	@Test
	void ca06_15_post_com_jid_completo_e_espacos_normaliza_como_no_cadastro() {
		assertThat(ok(adicionar("{\"jid\": \" " + PESSOA + " \"}"), 201).get("jid").asString()).isEqualTo(PESSOA);
		assertThat(ok(adicionar("{\"jid\": \"\\u00a05521977771111\\u3000\"}"), 201).get("jid").asString())
				.isEqualTo("5521977771111@s.whatsapp.net");
	}

	@Test
	void ca06_15_repetir_da_201_de_novo_com_a_mesma_linha_e_sem_duplicar() {
		var primeira = ok(adicionar("{\"jid\": \"" + PESSOA + "\"}"), 201);
		relogio.avancar(java.time.Duration.ofHours(1));
		var segunda = ok(adicionar("{\"jid\": \"5521977770000\"}"), 201);
		assertThat(segunda.get("criado_em").asString()).as("INSERT OR IGNORE: a linha é a original")
				.isEqualTo(primeira.get("criado_em").asString());
		assertThat(contar("SELECT count(*) FROM admin")).isEqualTo(1);
		assertThat(ok(leitura("/api/admins")).size()).isEqualTo(1);
	}

	@Test
	void ca06_15_grupo_da_422_admin_e_uma_pessoa_e_nao_grava() {
		espera(adicionar("{\"jid\": \"" + GRUPO_A + "\"}"), 422, "Admin é uma pessoa, não um grupo");
		espera(adicionar("{\"jid\": \"5511-123456@g.us\"}"), 422, "Admin é uma pessoa, não um grupo");
		assertThat(contar("SELECT count(*) FROM admin")).isZero();
	}

	@ParameterizedTest(name = "jid [{0}]")
	@ValueSource(strings = {"lixo", "", "   ", "abc@s.whatsapp.net", "status@broadcast", "123@lid", "５５２１", "5511 9"})
	void ca06_15_jid_invalido_da_422_do_normalizar_jid(String jid) {
		espera(adicionar("{\"jid\": \"" + jid + "\"}"), 422, MSG_JID);
		assertThat(contar("SELECT count(*) FROM admin")).isZero();
	}

	@Test
	void ca06_15_corpo_invalido_da_422_do_pydantic() {
		espera422(adicionar("{}"), "missing", "Field required", "body", "jid");
		espera422(adicionar("{\"jid\": 5}"), "string_type", "Input should be a valid string", "body", "jid");
		espera422(adicionar("{\"jid\": null}"), "string_type", "Input should be a valid string", "body", "jid");
		espera422(adicionar("nao é json"), "json_invalid", "JSON decode error", "body", 0);
		assertThat(status(adicionar("[1]"))).isEqualTo(422);
		assertThat(status(adicionar("null"))).isEqualTo(422);
		assertThat(contar("SELECT count(*) FROM admin")).isZero();
	}

	@Test
	void ca06_15_delete_com_digitos_ou_com_o_jid_completo_da_204() {
		admin(PESSOA, "2026-10-01T09:00:00");
		admin(JID_A, "2026-10-01T09:00:00");
		var r = apagar("/api/admins/5521977770000", tokenDoDono());
		assertThat(status(r)).isEqualTo(204);
		assertThat(texto(r)).isEmpty();
		assertThat(status(apagar("/api/admins/" + JID_A, tokenDoDono()))).isEqualTo(204);
		assertThat(contar("SELECT count(*) FROM admin")).isZero();
	}

	@Test
	void ca06_15_delete_inexistente_da_404_admin_nao_encontrado_e_repetir_tambem() {
		espera(apagar("/api/admins/5521977770000", tokenDoDono()), 404, "Admin não encontrado");
		admin(PESSOA, "2026-10-01T09:00:00");
		assertThat(status(apagar("/api/admins/" + PESSOA, tokenDoDono()))).isEqualTo(204);
		espera(apagar("/api/admins/" + PESSOA, tokenDoDono()), 404, "Admin não encontrado");
	}

	@Test
	void ca06_15_delete_de_jid_ascii_invalido_da_422_do_normalizar_jid() {
		espera(apagar("/api/admins/lixo", tokenDoDono()), 422, MSG_JID);
		espera(apagar("/api/admins/status@broadcast", tokenDoDono()), 422, MSG_JID);
		espera(apagar("/api/admins/abc@s.whatsapp.net", tokenDoDono()), 422, MSG_JID);
	}

	@Test
	void ca06_15_delete_de_um_grupo_valido_da_404_porque_admin_nunca_e_grupo() {
		espera(apagar("/api/admins/" + GRUPO_A, tokenDoDono()), 404, "Admin não encontrado");
	}

	@Test
	void ca06_15_admin_e_global_a_remocao_so_leva_o_jid_pedido() {
		admin(JID_A, "2026-10-01T09:00:00");
		admin(JID_B, "2026-10-01T09:00:00");
		apagar("/api/admins/" + JID_A, tokenDoDono());
		assertThat(jidsDe(ok(leitura("/api/admins")))).containsExactly(JID_B);
	}

	@Test
	void ca06_15_sem_token_da_401_em_todas_as_rotas_e_nada_muda() {
		admin(JID_A, "2026-10-01T09:00:00");
		espera(obter("/api/admins", null), 401, AUSENTE);
		espera(json("POST", "/api/admins", null, "{\"jid\": \"5521977770000\"}"), 401, AUSENTE);
		espera(apagar("/api/admins/" + JID_A, null), 401, AUSENTE);
		espera(apagar("/api/admins/" + JID_A, "lixo"), 401, INVALIDO);
		assertThat(contar("SELECT count(*) FROM admin")).isEqualTo(1);
	}

	@Test
	void ca06_15_as_escritas_auditam_o_status_real_sem_alvo_e_a_leitura_nao() {
		adicionar("{\"jid\": \"5521977770000\"}");
		adicionar("{\"jid\": \"" + GRUPO_A + "\"}");
		apagar("/api/admins/5521977770000", tokenDoDono());
		apagar("/api/admins/5521977770000", tokenDoDono());
		leitura("/api/admins");
		var l = auditoriaTodas();
		assertThat(l).extracting(m -> m.get("metodo") + " " + m.get("rota") + " " + m.get("status")).containsExactly(
				"POST /api/admins 201", "POST /api/admins 422", "DELETE /api/admins/{jid} 204", "DELETE /api/admins/{jid} 404");
		assertThat(l).allSatisfy(m -> assertThat(m.get("alvo")).as("jid não é parâmetro de id: sem alvo").isNull());
	}
}
