package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA06.1: {@code GET /api/conversas} no formato de {@code conversa_saida} (sem {@code resumo}, com {@code numero_apelido},
 * {@code destino_nome} e bools), por {@code ultima_mensagem_em} decrescente com nulos no fim, filtros {@code numero_id} e
 * {@code autorizada} (sozinhos e juntos) e o 422 do pydantic nos parâmetros. Portado de test_api.py
 * (test_listar_conversas_filtro), test_qa_custos.py (test_listagem_nao_traz_resumo) e test_painel_api.py.
 */
class ListaDeConversasTest extends BaseDeConversas {

	private long agente;
	private long servico;

	private void semear() {
		agente = agente("Agente Teste");
		servico = servico("Servico Teste");
	}

	@Test
	void ca06_1_formato_de_conversa_saida_sem_resumo_com_apelido_do_numero_nome_do_destino_e_bools() {
		semear();
		long c = conversa(n1, JID_A, "AGENTE", agente, 1, "2026-10-12T09:00:00");
		sql("UPDATE conversa SET apelido = 'Ana', responder_sempre = 1, limite_diario_usd = 1.5, resumo = 'texto do resumo', "
				+ "resumo_versao = 3, resumo_atualizado_em = '2026-10-12T08:00:00' WHERE id = ?", c);
		var lista = ok(leitura("/api/conversas"));
		assertThat(lista.size()).isEqualTo(1);
		var item = lista.get(0);
		assertThat(chaves(item)).containsExactlyElementsOf(CHAVES_DA_LISTA);
		assertThat(item.has("resumo")).isFalse();
		assertThat(item.get("autorizada").isBoolean()).isTrue();
		assertThat(item.get("autorizada").asBoolean()).isTrue();
		assertThat(item.get("responder_sempre").isBoolean()).isTrue();
		assertThat(item.get("responder_sempre").asBoolean()).isTrue();
		assertThat(item.get("numero_apelido").asString()).isEqualTo("Principal");
		assertThat(item.get("destino_nome").asString()).isEqualTo("Agente Teste");
		assertThat(item.get("limite_diario_usd").asDouble()).isEqualTo(1.5);
		assertThat(item.get("resumo_versao").asLong()).isEqualTo(3);
		assertThat(item.get("ultima_mensagem_em").asString()).isEqualTo("2026-10-12T09:00:00");
		assertThat(item.get("destino_modulo").isNull()).isTrue();
	}

	@Test
	void ca06_1_a_lista_nunca_leva_o_texto_do_resumo_nem_o_custo() {
		semear();
		long c = conversa(n1, JID_A, "AGENTE", agente, 1, null);
		sql("UPDATE conversa SET resumo = 'segredo grande do resumo' WHERE id = ?", c);
		var r = leitura("/api/conversas");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(texto(r)).contains(JID_A).doesNotContain("segredo grande do resumo").doesNotContain("\"resumo\"")
			.doesNotContain("custo_hoje");
		// port: test_listagem_nao_traz_resumo
	}

	@Test
	void ca06_1_destino_nome_e_o_do_agente_ou_do_servico_conforme_o_tipo_mesmo_com_ids_iguais() {
		semear();
		sql("UPDATE servico SET id = ? WHERE id = ?", agente, servico);
		long a = conversa(n1, JID_A, "AGENTE", agente, 1, "2026-10-12T09:00:00");
		long s = conversa(n1, JID_B, "SERVICO", agente, 1, "2026-10-12T08:00:00");
		long p = pendente(n1, JID_C, null);
		var lista = ok(leitura("/api/conversas"));
		assertThat(idsDe(lista)).containsExactly(a, s, p);
		assertThat(lista.get(0).get("destino_nome").asString()).isEqualTo("Agente Teste");
		assertThat(lista.get(1).get("destino_nome").asString()).isEqualTo("Servico Teste");
		assertThat(lista.get(2).get("destino_nome").isNull()).isTrue();
		assertThat(lista.get(2).get("destino_tipo").isNull()).isTrue();
	}

	@Test
	void ca06_1_ordena_por_ultima_mensagem_decrescente_com_as_sem_mensagem_no_fim() {
		semear();
		long velha = conversa(n1, JID_A, "AGENTE", agente, 1, "2026-10-11T23:00:00");
		long nova = conversa(n1, JID_B, "AGENTE", agente, 1, "2026-10-12T10:30:00");
		long nula = conversa(n1, JID_C, "AGENTE", agente, 1, null);
		long meio = conversa(n1, GRUPO_A, "AGENTE", agente, 0, "2026-10-12T08:00:00");
		assertThat(idsDe(ok(leitura("/api/conversas")))).containsExactly(nova, meio, velha, nula);
	}

	@Test
	void ca06_1_filtro_autorizada_true_false_e_a_lista_inteira_sem_filtro() {
		semear();
		long aut = conversa(n1, JID_A, "AGENTE", agente, 1, "2026-10-12T09:00:00");
		long pend = pendente(n1, JID_B, "Zé");
		assertThat(idsDe(ok(leitura("/api/conversas")))).containsExactlyInAnyOrder(aut, pend);
		assertThat(idsDe(ok(leitura("/api/conversas?autorizada=true")))).containsExactly(aut);
		assertThat(idsDe(ok(leitura("/api/conversas?autorizada=false")))).containsExactly(pend);
		// port: test_listar_conversas_filtro
	}

	@ParameterizedTest(name = "autorizada={0}")
	@ValueSource(strings = { "true", "TRUE", "1", "yes", "Yes", "on", "t", "y" })
	void ca06_1_autorizada_aceita_os_verdadeiros_do_pydantic(String valor) {
		semear();
		long aut = conversa(n1, JID_A, "AGENTE", agente, 1, null);
		pendente(n1, JID_B, null);
		assertThat(idsDe(ok(leitura("/api/conversas?autorizada=" + valor)))).containsExactly(aut);
	}

	@ParameterizedTest(name = "autorizada={0}")
	@ValueSource(strings = { "false", "FALSE", "0", "no", "No", "off", "f", "n" })
	void ca06_1_autorizada_aceita_os_falsos_do_pydantic(String valor) {
		semear();
		conversa(n1, JID_A, "AGENTE", agente, 1, null);
		long pend = pendente(n1, JID_B, null);
		assertThat(idsDe(ok(leitura("/api/conversas?autorizada=" + valor)))).containsExactly(pend);
	}

	@Test
	void ca06_1_filtro_numero_id_so_traz_as_conversas_do_numero() {
		semear();
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long a = conversa(n1, JID_A, "AGENTE", agente, 1, "2026-10-12T09:00:00");
		long b = conversa(n2, JID_A, "AGENTE", agente, 1, "2026-10-12T08:00:00");
		assertThat(idsDe(ok(leitura("/api/conversas?numero_id=" + n1)))).containsExactly(a);
		var doN2 = ok(leitura("/api/conversas?numero_id=" + n2));
		assertThat(idsDe(doN2)).containsExactly(b);
		assertThat(doN2.get(0).get("numero_apelido").asString()).isEqualTo("Outro Número");
		assertThat(ok(leitura("/api/conversas?numero_id=987654")).size()).isZero();
	}

	@Test
	void ca06_1_filtros_juntos_combinam_com_and() {
		semear();
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		conversa(n1, JID_A, "AGENTE", agente, 1, null);
		long pend1 = pendente(n1, JID_B, null);
		conversa(n2, JID_A, "AGENTE", agente, 1, null);
		pendente(n2, JID_B, null);
		assertThat(idsDe(ok(leitura("/api/conversas?numero_id=" + n1 + "&autorizada=false")))).containsExactly(pend1);
		assertThat(ok(leitura("/api/conversas?numero_id=" + n1 + "&autorizada=true")).size()).isEqualTo(1);
		assertThat(ok(leitura("/api/conversas?autorizada=false&numero_id=" + n2)).size()).isEqualTo(1);
	}

	@Test
	void ca06_1_sem_conversas_devolve_lista_vazia() {
		var r = leitura("/api/conversas");
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("[]");
	}

	@Test
	void ca06_1_apelido_unicode_e_longo_volta_igual() {
		semear();
		long c = conversa(n1, JID_A, "AGENTE", agente, 1, null);
		String apelido = "Zé 🎉 שלום مرحبا " + "x".repeat(30);
		sql("UPDATE conversa SET apelido = ? WHERE id = ?", apelido, c);
		assertThat(ok(leitura("/api/conversas")).get(0).get("apelido").asString()).isEqualTo(apelido);
	}

	// --- 422 do pydantic na query ---

	@Test
	void ca06_1_numero_id_zero_da_422_greater_than_equal() {
		espera422(leitura("/api/conversas?numero_id=0"), "greater_than_equal", MAIOR_QUE_UM, "query", "numero_id");
	}

	@Test
	void ca06_1_autorizada_talvez_da_422_bool_parsing() {
		espera422(leitura("/api/conversas?autorizada=talvez"), "bool_parsing",
				"Input should be a valid boolean, unable to interpret input", "query", "autorizada");
	}

	@ParameterizedTest(name = "numero_id={0}")
	@ValueSource(strings = { "1.5", "1e2", "abc", "" })
	void ca06_1_numero_id_que_nao_e_inteiro_da_422_int_parsing(String valor) {
		espera422(leitura("/api/conversas?numero_id=" + valor), "int_parsing", INT_PARSING, "query", "numero_id");
	}

	@Test
	void ca06_1_numero_id_acima_do_maximo_da_422_less_than_equal() {
		espera422(leitura("/api/conversas?numero_id=9223372036854775808"), "less_than_equal", MENOR_QUE_MAX, "query",
				"numero_id");
	}

	@Test
	void ca06_1_dois_parametros_ruins_dao_os_dois_erros_na_ordem_da_assinatura() {
		var r = leitura("/api/conversas?autorizada=talvez&numero_id=0");
		assertThat(erros(r)).containsExactly(erro("greater_than_equal", MAIOR_QUE_UM, "query", "numero_id"),
				erro("bool_parsing", "Input should be a valid boolean, unable to interpret input", "query", "autorizada"));
	}

	@Test
	void ca06_1_filtro_invalido_nao_vaza_conversa_nenhuma() {
		semear();
		conversa(n1, JID_A, "AGENTE", agente, 1, null);
		var r = leitura("/api/conversas?numero_id=0");
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).doesNotContain(JID_A);
	}

	@Test
	void ca06_1_a_leitura_nao_grava_auditoria_e_sem_token_da_401() {
		semear();
		conversa(n1, JID_A, "AGENTE", agente, 1, null);
		ok(leitura("/api/conversas"));
		assertThat(auditoriaTodas()).isEmpty();
		espera(obter("/api/conversas", null), 401, AUSENTE);
		espera(obter("/api/conversas", "lixo"), 401, INVALIDO);
	}
}
