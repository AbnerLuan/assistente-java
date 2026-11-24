package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA06.2: {@code GET /api/conversas/{id}} tem o formato da lista mais {@code custo_hoje} e {@code custo_mes}, que somam só
 * o {@code uso} da própria conversa (filtro por {@code conversa_id}, nunca pelo jid); 404 {@code Conversa não encontrado};
 * {@code {id}} fora de 1..2^63-1 dá 422. Portado de test_qa_custos.py (test_detalhe_traz_custo_de_hoje_e_do_mes_so_do_jid),
 * test_api.py (test_jid_so_digitos_na_url, test_conversa_inexistente_404_em_tudo) e test_painel_api.py.
 */
class DetalheDeConversaTest extends BaseDeConversas {

	@Test
	void ca06_2_o_detalhe_tem_as_chaves_da_lista_mais_custo_hoje_e_custo_mes_na_ordem_do_python() {
		long agente = agente("Agente Teste");
		long c = conversa(n1, JID_A, "AGENTE", agente, 1, "2026-10-12T09:00:00");
		sql("UPDATE conversa SET apelido = 'Ana', resumo = 'resumo secreto' WHERE id = ?", c);
		var d = ok(leitura(url(c)));
		assertThat(chaves(d)).containsExactlyElementsOf(CHAVES_DO_DETALHE);
		assertThat(d.has("resumo")).isFalse();
		assertThat(d.get("id").asLong()).isEqualTo(c);
		assertThat(d.get("autorizada").isBoolean()).isTrue();
		assertThat(d.get("numero_apelido").asString()).isEqualTo("Principal");
		assertThat(d.get("destino_nome").asString()).isEqualTo("Agente Teste");
		assertThat(d.get("custo_hoje").asDouble()).isZero();
		assertThat(d.get("custo_mes").asDouble()).isZero();
	}

	@Test
	void ca06_2_sem_uso_os_custos_saem_como_float_zero_0_0() {
		long c = novaConversa(JID_A);
		var r = leitura(url(c));
		assertThat(compacto(r)).contains("\"custo_hoje\":0.0").contains("\"custo_mes\":0.0");
	}

	@Test
	void ca06_2_custos_somam_so_o_uso_da_propria_conversa_e_nao_o_de_outra_com_o_mesmo_jid() {
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long a = novaConversa(n1, JID_A, 1);
		long linha = novaConversa(n2, JID_A, 1); // mesmo jid em outro número
		String agora = hoje() + "T09:00:00";
		uso(JID_A, a, null, "claude-sonnet-5", 0.25, agora);
		uso(JID_A, linha, null, "claude-sonnet-5", 100.0, agora);
		uso(JID_A, null, null, "claude-sonnet-5", 7.0, agora); // uso sem conversa_id: não é de nenhuma
		uso(JID_B, novaConversa(JID_B), null, "claude-sonnet-5", 50.0, agora);
		var d = ok(leitura(url(a)));
		assertThat(d.get("custo_hoje").asDouble()).isEqualTo(0.25);
		assertThat(d.get("custo_mes").asDouble()).isEqualTo(0.25);
		var da = ok(leitura(url(linha)));
		assertThat(da.get("custo_hoje").asDouble()).isEqualTo(100.0);
		// port: test_detalhe_traz_custo_de_hoje_e_do_mes_so_do_jid
	}

	@Test
	void ca06_2_as_bordas_de_hoje_e_do_mes_comparam_o_texto_de_criado_em_como_o_sql_do_python() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 12, 0, 0));
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 1.0, "2026-10-15T00:00:00"); // hoje, mês
		uso(JID_A, c, null, "m", 2.0, "2026-10-14T23:59:59"); // só mês
		uso(JID_A, c, null, "m", 4.0, "2026-10-01T00:00:00"); // só mês (primeiro instante)
		uso(JID_A, c, null, "m", 8.0, "2026-09-30T23:59:59"); // fora
		var d = ok(leitura(url(c)));
		assertThat(d.get("custo_hoje").asDouble()).isEqualTo(1.0);
		assertThat(d.get("custo_mes").asDouble()).isEqualTo(7.0);
	}

	@Test
	void ca06_2_uso_com_data_no_futuro_conta_porque_a_comparacao_e_de_texto_criado_em_maior_ou_igual() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 12, 0, 0));
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 3.0, "2026-10-16T01:00:00");
		var d = ok(leitura(url(c)));
		assertThat(d.get("custo_hoje").asDouble()).isEqualTo(3.0);
		assertThat(d.get("custo_mes").asDouble()).isEqualTo(3.0);
	}

	@Test
	void ca06_2_o_valor_real_sai_no_texto_do_repr_do_python() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 12, 0, 0));
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 0.0005, "2026-10-15T08:00:00");
		var r = leitura(url(c));
		assertThat(compacto(r)).contains("\"custo_hoje\":0.0005").contains("\"custo_mes\":0.0005");
		sql("UPDATE uso SET custo_usd = 0.00001");
		assertThat(compacto(leitura(url(c)))).contains("\"custo_hoje\":1e-05");
		sql("UPDATE uso SET custo_usd = 2");
		assertThat(compacto(leitura(url(c)))).contains("\"custo_hoje\":2.0");
	}

	@Test
	void ca06_2_conversa_pendente_sem_destino_vem_com_destino_nome_nulo() {
		long c = pendente(n1, JID_A, "Zé");
		var d = ok(leitura(url(c)));
		assertThat(d.get("destino_tipo").isNull()).isTrue();
		assertThat(d.get("destino_nome").isNull()).isTrue();
		assertThat(d.get("autorizada").asBoolean()).isFalse();
		assertThat(d.get("apelido").asString()).isEqualTo("Zé");
	}

	@Test
	void ca06_2_conversa_inexistente_da_404_conversa_nao_encontrado() {
		espera(leitura(url(987654)), 404, NAO_ENCONTRADA);
		espera(leitura(url(MAIOR_ID)), 404, NAO_ENCONTRADA);
	}

	@Test
	void ca06_2_os_digitos_do_telefone_na_url_sao_lidos_como_id_inexistente_e_dao_404() {
		long c = novaConversa(MEU_JID);
		espera(leitura("/api/conversas/" + MEU_NUMERO), 404, NAO_ENCONTRADA);
		assertThat(status(leitura(url(c)))).isEqualTo(200);
		// port: test_jid_so_digitos_na_url
	}

	@Test
	void ca06_2_id_zero_e_acima_do_maximo_dao_422() {
		espera422(leitura(url(0)), "greater_than_equal", MAIOR_QUE_UM, "path", "id");
		espera422(leitura("/api/conversas/-1"), "greater_than_equal", MAIOR_QUE_UM, "path", "id");
		espera422(leitura("/api/conversas/9223372036854775808"), "less_than_equal", MENOR_QUE_MAX, "path", "id");
	}

	@ParameterizedTest(name = "id={0}")
	@ValueSource(strings = {"abc", "1.5", "status@broadcast", "1e2"})
	void ca06_2_id_que_nao_e_inteiro_da_422_int_parsing(String id) {
		espera422(leitura("/api/conversas/" + id) /* @ literal: o MockMvc recodificaria %40 em %2540; no fio %40 dá 422 igual ao Python (paridade) */,
				"int_parsing", INT_PARSING, "path", "id");
	}

	@Test
	void ca06_2_sem_token_da_401_e_token_ruim_da_401_invalido() {
		long c = novaConversa(JID_A);
		espera(obter(url(c), null), 401, AUSENTE);
		espera(obter(url(c), "lixo"), 401, INVALIDO);
	}

	@Test
	void ca06_2_a_leitura_nao_grava_auditoria() {
		long c = novaConversa(JID_A);
		ok(leitura(url(c)));
		assertThat(auditoriaTodas()).isEmpty();
	}
}
