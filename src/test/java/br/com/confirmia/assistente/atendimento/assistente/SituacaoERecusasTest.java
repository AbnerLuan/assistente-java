package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * CA17.4 (GET /api/atendimento/assistente, at.py:601-604) e CA17.5 (recusas na ordem 409, 404, 429, sem pedido à falsa e sem linha
 * nova). Portes de CA42.3 e do test_ca42_9_ordem_das_recusas e test_o_detail_dos_erros_e_so_o_texto_fixo.
 */
class SituacaoERecusasTest extends BaseDaAssistente {

	// port: test_spec42_assistente.py::test_ca42_3_situacao_traz_modelo_limites_e_tokens_do_mes (texto cru, novo)
	@Test
	void ca17_4_situacao_em_texto_cru_com_as_chaves_na_ordem() {
		var r = get(R_SITUACAO);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"configurada\":true,\"modelo\":\"claude-sonnet-5-5\",\"tokens_do_mes\":{\"entrada\":0,\"saida\":0,"
				+ "\"total\":0},\"limites\":{\"por_hora\":30,\"por_dia\":300,\"pergunta_max\":4000,\"rodadas\":8,\"prazo_s\":90}}");
		assertThat(chamadas()).as("a situação não chama a Anthropic").isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_3_sem_chave_diz_nao_configurada_e_perguntar_da_409
	@Test
	void ca17_4_sem_chave_ausente_vazia_ou_so_espaco_diz_nao_configurada_e_perguntar_da_409() {
		for (String valor : new String[] { null, "", "   " }) {
			config17.chave = valor;
			assertThat(ok(get(R_SITUACAO)).path("configurada").asBoolean()).as("[" + valor + "]").isFalse();
			var r = perguntar("oi");
			assertThat(r.status()).isEqualTo(409);
			assertThat(r.corpo()).isEqualTo("{\"detail\":\"" + TEXTO_NAO_CONFIGURADA + "\"}");
		}
		assertThat(chamadas()).isEmpty();
		assertThat(linhas()).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_3_situacao_traz_modelo_limites_e_tokens_do_mes
	@Test
	void ca17_4_modelo_do_ambiente_vai_na_situacao_e_no_pedido_e_os_tokens_do_mes_somam() {
		config17.modelo = "  claude-teste-9  ";
		assertThat(ok(get(R_SITUACAO)).path("modelo").asString()).isEqualTo("claude-teste-9");
		perguntarOk("oi");
		assertThat(chamada(0).path("model").asString()).isEqualTo("claude-teste-9");
		var t = ok(get(R_SITUACAO)).path("tokens_do_mes");
		assertThat(t.path("entrada").asInt()).isEqualTo(10);
		assertThat(t.path("saida").asInt()).isEqualTo(5);
		assertThat(t.path("total").asInt()).isEqualTo(15);
	}

	@Test
	void ca17_4_modelo_em_branco_cai_no_padrao_e_linhas_de_antes_do_dia_1_nao_contam() {
		config17.modelo = "   ";
		assertThat(ok(get(R_SITUACAO)).path("modelo").asString()).isEqualTo("claude-sonnet-5-5");
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, tokens_entrada, tokens_saida, criado_em) "
				+ "VALUES ('f', NULL, 'master', 'assistant', 'r', 100, 50, '2026-09-30T23:59:59')").update();
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, tokens_entrada, tokens_saida, criado_em) "
				+ "VALUES ('f', NULL, 'master', 'assistant', 'r', 7, 3, '2026-10-01T00:00:00')").update();
		var t = ok(get(R_SITUACAO)).path("tokens_do_mes");
		assertThat(t.path("entrada").asInt()).isEqualTo(7);
		assertThat(t.path("total").asInt()).isEqualTo(10);
	}

	// port: test_spec42_assistente.py::test_ca42_3_sem_chave_nem_cria_o_cliente_real
	@Test
	void ca17_5_sem_chave_o_409_vem_antes_de_tudo_e_nada_e_chamado() {
		config17.chave = null;
		semearPerguntas(30, 5, null, "master");
		long antes = totalDeLinhas();
		var r = perguntar("oi", "nao-existe");
		assertThat(r.status()).as("409 antes do 404 e do 429").isEqualTo(409);
		assertThat(r.detail()).isEqualTo(TEXTO_NAO_CONFIGURADA);
		assertThat(chamadas()).isEmpty();
		assertThat(totalDeLinhas()).isEqualTo(antes);
	}

	// port: test_spec42_assistente.py::test_ca42_9_ordem_das_recusas_409_depois_404_depois_429
	@Test
	void ca17_5_fio_inexistente_da_404_antes_dos_limites_e_o_429_vem_por_ultimo() {
		semearPerguntas(30, 5, null, "master");
		long antes = totalDeLinhas();
		var nao = perguntar("oi", "nao-existe");
		assertThat(nao.status()).isEqualTo(404);
		assertThat(nao.detail()).isEqualTo("Conversa não encontrada");
		var limite = perguntar("oi");
		assertThat(limite.status()).isEqualTo(429);
		assertThat(limite.detail()).isEqualTo(TEXTO_LIMITE);
		assertThat(chamadas()).isEmpty();
		assertThat(totalDeLinhas()).isEqualTo(antes);
	}

	// port: test_spec42_assistente.py::test_o_detail_dos_erros_e_so_o_texto_fixo (e test_spec15_textos.py:118-120)
	@Test
	void ca17_5_o_detail_e_so_o_texto_fixo_e_a_pergunta_nunca_aparece() {
		var r = perguntar("pergunta-no-detail", "inexistente");
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"Conversa não encontrada\"}");
		config17.chave = "";
		var c = perguntar("pergunta-no-detail");
		assertThat(c.corpo()).doesNotContain("pergunta-no-detail");
		config17.zerar();
		semearPerguntas(30, 5, null, "master");
		assertThat(perguntar("pergunta-no-detail").corpo()).isEqualTo("{\"detail\":\"" + TEXTO_LIMITE + "\"}");
		assertThat(List.of(r.corpo(), c.corpo())).allMatch(t -> !t.contains("pergunta-no-detail"));
	}
}
