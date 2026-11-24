package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA06.8: {@code POST /api/conversas/{id}/limpar} ({@code limpar_contexto}, {@code db.py:508-516}): {@code contexto_desde_id}
 * vai ao maior id de mensagem da conversa (0 se não houver), {@code janela_desde_id} a 0, {@code resumo} e
 * {@code resumo_atualizado_em} a null e {@code resumo_versao} soma 1; as mensagens ficam; devolve o detalhe.
 */
class LimparConversaTest extends BaseDeConversas {

	private MvcResult limpar(long id) {
		return semCorpo("POST", url(id, "/limpar"), tokenDoDono());
	}

	@Test
	void ca06_8_deixa_as_colunas_como_o_python_e_devolve_o_detalhe() {
		long c = novaConversa(JID_A);
		mensagem(c, "user", "um");
		long ultima = mensagem(c, "assistant", "dois");
		sql("UPDATE conversa SET resumo = 'resumo antigo', resumo_atualizado_em = '2026-10-01T08:00:00', resumo_versao = 4, "
				+ "janela_desde_id = 9, contexto_desde_id = 1, extraido_ate_id = 1, apelido = 'Ana' WHERE id = ?", c);
		var d = ok(limpar(c));
		assertThat(chaves(d)).containsExactlyElementsOf(CHAVES_DO_DETALHE);
		assertThat(d.get("contexto_desde_id").asLong()).isEqualTo(ultima);
		assertThat(d.get("janela_desde_id").asLong()).isZero();
		assertThat(d.get("resumo_atualizado_em").isNull()).isTrue();
		assertThat(d.get("resumo_versao").asLong()).isEqualTo(5);
		assertThat(d.has("resumo")).isFalse();
		var linha = conversaNoBanco(c);
		assertThat(linha).containsEntry("contexto_desde_id", ultima).containsEntry("janela_desde_id", 0L)
				.containsEntry("resumo", null).containsEntry("resumo_atualizado_em", null).containsEntry("resumo_versao", 5L)
				.containsEntry("extraido_ate_id", 1L).containsEntry("apelido", "Ana");
	}

	@Test
	void ca06_8_nao_apaga_nenhuma_mensagem() {
		long c = novaConversa(JID_A);
		mensagem(c, "user", "um");
		mensagem(c, "assistant", "dois");
		ok(limpar(c));
		assertThat(contar("SELECT count(*) FROM mensagem WHERE conversa_id = " + c)).isEqualTo(2);
	}

	@Test
	void ca06_8_conversa_sem_mensagens_deixa_o_contexto_em_zero() {
		long c = novaConversa(JID_A);
		sql("UPDATE conversa SET contexto_desde_id = 5 WHERE id = ?", c);
		var d = ok(limpar(c));
		assertThat(d.get("contexto_desde_id").asLong()).isZero();
		assertThat(d.get("resumo_versao").asLong()).isEqualTo(1);
	}

	@Test
	void ca06_8_o_maior_id_e_so_o_da_propria_conversa_e_nao_o_de_outra() {
		long a = novaConversa(JID_A);
		long b = novaConversa(JID_B);
		long deA = mensagem(a, "user", "de A");
		mensagem(b, "user", "de B 1");
		mensagem(b, "user", "de B 2");
		var d = ok(limpar(a));
		assertThat(d.get("contexto_desde_id").asLong()).isEqualTo(deA);
		assertThat(conversaNoBanco(b)).containsEntry("contexto_desde_id", 0L).containsEntry("resumo_versao", 0L);
	}

	@Test
	void ca06_8_limpar_duas_vezes_soma_a_versao_duas_vezes() {
		long c = novaConversa(JID_A);
		ok(limpar(c));
		var d = ok(limpar(c));
		assertThat(d.get("resumo_versao").asLong()).isEqualTo(2);
	}

	@Test
	void ca06_8_conversa_inexistente_da_404_id_invalido_da_422_e_sem_token_da_401() {
		espera(limpar(987654), 404, NAO_ENCONTRADA);
		espera422(limpar(0), "greater_than_equal", MAIOR_QUE_UM, "path", "id");
		long c = novaConversa(JID_A);
		espera(semCorpo("POST", url(c, "/limpar"), null), 401, AUSENTE);
		assertThat(conversaNoBanco(c)).containsEntry("resumo_versao", 0L);
	}

	@Test
	void ca06_8_limpar_audita_com_alvo_id_e_status_200() {
		long c = novaConversa(JID_A);
		limpar(c);
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(l.getFirst()).containsEntry("rota", "/api/conversas/{id}/limpar").containsEntry("metodo", "POST")
				.containsEntry("alvo", "{\"id\": " + c + "}").containsEntry("status", 200L);
	}
}
