package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA06.6 (apagar com a cascata do schema; {@code mensagem_enviada.conversa_id} vira null; {@code uso} fica) e CA06.7
 * (trocar o destino com {@code validar_destino}) no PESSOAL. Portado de test_api.py (apagar em cascata), test_volta6.py
 * (destino inativo), test_qa_custos.py (uso sobrevive) e test_painel_api.py. O ATENDIMENTO fica em
 * {@link ConversasNoAtendimentoTest}.
 */
class ApagarEDestinoDeConversaTest extends BaseDeConversas {

	private MvcResult trocarDestino(long id, String json) {
		return json("PUT", url(id, "/destino"), tokenDoDono(), json);
	}

	// --- CA06.6 ---

	@Test
	void ca06_6_apagar_da_204_e_leva_mensagens_fatos_perfil_e_lembretes_pela_cascata() {
		long c = novaConversa(JID_A);
		long outra = novaConversa(JID_B);
		mensagem(c, "user", "oi");
		mensagem(outra, "user", "da outra");
		fato(c, "f", "manual");
		fato(outra, "fato da outra", "manual");
		perfilDe(c, "p");
		sql("INSERT INTO lembrete (conversa_id, jid, texto, disparar_em) VALUES (?, ?, 'l', '2999-01-01T00:00:00')", c, JID_A);
		var r = apagar(url(c), tokenDoDono());
		assertThat(status(r)).isEqualTo(204);
		assertThat(texto(r)).isEmpty();
		assertThat(contar("SELECT count(*) FROM conversa WHERE id = " + c)).isZero();
		for (String tabela : new String[]{"mensagem", "fato", "perfil", "lembrete"}) {
			assertThat(contar("SELECT count(*) FROM " + tabela + " WHERE conversa_id = " + c)).as(tabela).isZero();
		}
		// a outra conversa fica inteira
		assertThat(contar("SELECT count(*) FROM mensagem WHERE conversa_id = " + outra)).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id = " + outra)).isEqualTo(1);
		// port: test_apagar_conversa_apaga_memoria_em_cascata
	}

	@Test
	void ca06_6_mensagem_enviada_fica_com_conversa_id_nulo_e_o_uso_continua() {
		long c = novaConversa(JID_A);
		sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'WA1', ?, '2026-10-01T09:00:00')",
				n1, c);
		uso(JID_A, c, null, "claude-sonnet-5", 1.0, "2026-10-01T09:00:00");
		assertThat(status(apagar(url(c), tokenDoDono()))).isEqualTo(204);
		assertThat(linhaDe("SELECT * FROM mensagem_enviada WHERE wa_msg_id = 'WA1'")).containsEntry("conversa_id", null);
		assertThat(contar("SELECT count(*) FROM uso WHERE jid = '" + JID_A + "'")).isEqualTo(1);
		// port: test_uso_sobrevive_a_conversa_apagada
	}

	@Test
	void ca06_6_conversa_inexistente_da_404_e_id_invalido_da_422_sem_apagar_nada() {
		long c = novaConversa(JID_A);
		espera(apagar(url(987654), tokenDoDono()), 404, NAO_ENCONTRADA);
		espera422(apagar(url(0), tokenDoDono()), "greater_than_equal", MAIOR_QUE_UM, "path", "id");
		assertThat(contarConversas()).isEqualTo(1);
		assertThat(status(apagar(url(c), tokenDoDono()))).isEqualTo(204);
		espera(apagar(url(c), tokenDoDono()), 404, NAO_ENCONTRADA);
	}

	@Test
	void ca06_6_apagar_nao_apaga_a_conversa_do_mesmo_jid_em_outro_numero() {
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long a = novaConversa(n1, JID_A, 1);
		long b = novaConversa(n2, JID_A, 1);
		mensagem(b, "user", "do outro numero");
		assertThat(status(apagar(url(a), tokenDoDono()))).isEqualTo(204);
		assertThat(contarConversas()).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM mensagem WHERE conversa_id = " + b)).isEqualTo(1);
	}

	@Test
	void ca06_6_apagar_audita_com_status_204_e_alvo_id_e_sem_token_da_401() {
		long c = novaConversa(JID_A);
		espera(apagar(url(c), null), 401, AUSENTE);
		assertThat(contarConversas()).isEqualTo(1);
		apagar(url(c), tokenDoDono());
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(l.getFirst()).containsEntry("metodo", "DELETE").containsEntry("rota", "/api/conversas/{id}")
				.containsEntry("alvo", "{\"id\": " + c + "}").containsEntry("status", 204L);
	}

	// --- CA06.7 ---

	@Test
	void ca06_7_troca_o_destino_para_servico_e_devolve_o_detalhe() {
		long agente = agente("Agente Teste");
		long servico = servico("Servico Teste");
		long c = conversa(n1, JID_A, "AGENTE", agente, 1, null);
		var d = ok(trocarDestino(c, "{\"tipo\": \"SERVICO\", \"id\": " + servico + "}"));
		assertThat(chaves(d)).containsExactlyElementsOf(CHAVES_DO_DETALHE);
		assertThat(d.get("destino_tipo").asString()).isEqualTo("SERVICO");
		assertThat(d.get("destino_id").asLong()).isEqualTo(servico);
		assertThat(d.get("destino_nome").asString()).isEqualTo("Servico Teste");
		assertThat(conversaNoBanco(c)).containsEntry("destino_tipo", "SERVICO").containsEntry("destino_id", servico)
				.containsEntry("destino_modulo", null);
		// port: test_mudar_destino
	}

	@Test
	void ca06_7_destino_de_pendente_sem_destino_antes_funciona_mas_nao_autoriza() {
		long agente = agente("Agente Teste");
		long c = pendente(n1, JID_A, "Zé");
		var d = ok(trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": " + agente + "}"));
		assertThat(d.get("destino_tipo").asString()).isEqualTo("AGENTE");
		assertThat(d.get("autorizada").asBoolean()).isFalse();
	}

	@Test
	void ca06_7_os_erros_de_destino_sao_os_do_cadastro_e_o_destino_antigo_fica() {
		long ativo = agente("Ativo");
		long c = conversa(n1, JID_A, "AGENTE", ativo, 1, null);
		espera(trocarDestino(c, "{\"tipo\": \"XPTO\", \"id\": 1}"), 422,
				"Tipo de destino desconhecido: XPTO. Existem: ['AGENTE', 'SERVICO']");
		espera(trocarDestino(c, "{\"tipo\": \"MODULO\", \"modulo\": \"atendimento\"}"), 422,
				"Tipo de destino desconhecido: MODULO. Existem: ['AGENTE', 'SERVICO']");
		espera(trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": 1, \"modulo\": \"x\"}"), 422, "O destino AGENTE não leva módulo");
		espera(trocarDestino(c, "{\"tipo\": \"AGENTE\"}"), 422, "O destino AGENTE precisa do id");
		espera(trocarDestino(c, "{\"tipo\": \"SERVICO\", \"id\": 999}"), 422, "SERVICO 999 não existe");
		assertThat(conversaNoBanco(c)).containsEntry("destino_tipo", "AGENTE").containsEntry("destino_id", ativo);
		// port: test_mudar_destino (os 422)
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"AGENTE", "SERVICO"})
	void ca06_7_destino_inativo_da_409_e_o_antigo_fica_como_estava(String tipo) {
		long ativo = agente("Ativo");
		long c = conversa(n1, JID_A, "AGENTE", ativo, 1, null);
		long inativo = tipo.equals("AGENTE") ? agente("Inativo", "p", "m", "[]", 0) : servico("Inativo", "https://servico.exemplo.test/x", "{}", 0, 0);
		var antes = conversaNoBanco(c);
		var r = trocarDestino(c, "{\"tipo\": \"" + tipo + "\", \"id\": " + inativo + "}");
		espera(r, 409, tipo + " " + inativo + " está inativo: ative-o antes de apontar uma conversa para ele");
		assertThat(conversaNoBanco(c)).isEqualTo(antes);
		// port: test_put_destino_inativo_409_e_destino_antigo_fica
	}

	@Test
	void ca06_7_destino_inexistente_continua_422_e_nao_409() {
		long c = conversa(n1, JID_A, "AGENTE", agente("A"), 1, null);
		assertThat(status(trocarDestino(c, "{\"tipo\": \"SERVICO\", \"id\": 999}"))).isEqualTo(422);
		// port: test_destino_inexistente_continua_422_nao_409
	}

	@Test
	void ca06_7_conversa_inexistente_da_404_antes_da_validacao_do_destino() {
		long inativo = agente("Inativo", "p", "m", "[]", 0);
		espera(trocarDestino(987654, "{\"tipo\": \"AGENTE\", \"id\": " + inativo + "}"), 404, NAO_ENCONTRADA);
		espera(trocarDestino(987654, "{\"tipo\": \"XPTO\"}"), 404, NAO_ENCONTRADA);
		// port: test_put_destino_inativo_em_jid_inexistente_da_404_antes
	}

	@Test
	void ca06_7_o_422_do_corpo_vem_antes_do_404() {
		espera422(trocarDestino(987654, "{\"tipo\": \"AGENTE\", \"id\": 0}"), "greater_than_equal", MAIOR_QUE_UM, "body", "id");
		espera422(trocarDestino(987654, "{}"), "missing", "Field required", "body", "tipo");
		espera422(trocarDestino(987654, "{\"tipo\": null}"), "string_type", "Input should be a valid string", "body", "tipo");
	}

	@Test
	void ca06_7_servico_com_o_mesmo_id_de_agente_inativo_nao_se_confunde_com_ele() {
		long agente = agente("Inativo", "p", "m", "[]", 0);
		long servico = servico("Ativo");
		sql("UPDATE servico SET id = ? WHERE id = ?", agente, servico);
		long c = conversa(n1, JID_A, "AGENTE", agente("Outro"), 1, null);
		var d = ok(trocarDestino(c, "{\"tipo\": \"SERVICO\", \"id\": " + agente + "}"));
		assertThat(d.get("destino_nome").asString()).isEqualTo("Ativo");
		// port: test_servico_com_mesmo_id_de_agente_inativo_nao_confunde
	}

	@Test
	void ca06_7_id_do_destino_so_aceita_inteiro_do_json() {
		// FI-1, regra 1: texto e real não viram inteiro
		long agente = agente("A");
		long c = conversa(n1, JID_A, "AGENTE", agente("Outro"), 1, null);
		espera422(trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": \"" + agente + "\"}"), "int_type",
				"Input should be a valid integer", "body", "id");
		espera422(trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": " + agente + ".0}"), "int_type",
				"Input should be a valid integer", "body", "id");
		ok(trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": " + agente + "}"));
		espera422(trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": 1.5}"), "int_type",
				"Input should be a valid integer", "body", "id");
	}

	@Test
	void ca06_7_destino_id_enorme_da_422_e_nunca_500() {
		long c = novaConversa(JID_A);
		espera422(trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": 9223372036854775808}"), "less_than_equal", MENOR_QUE_MAX,
				"body", "id");
	}

	@Test
	void ca06_7_trocar_o_destino_audita_com_status_real_inclusive_409() {
		long c = novaConversa(JID_A);
		long inativo = agente("Inativo", "p", "m", "[]", 0);
		trocarDestino(c, "{\"tipo\": \"AGENTE\", \"id\": " + inativo + "}");
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(l.getFirst()).containsEntry("rota", "/api/conversas/{id}/destino").containsEntry("status", 409L)
				.containsEntry("alvo", "{\"id\": " + c + "}");
	}
}
