package br.com.confirmia.assistente.custos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.conversas.BaseDeConversas;
import tools.jackson.databind.JsonNode;

/**
 * CA06.14: {@code GET /api/custos?dias=} (1 a 366, padrão 30) com os relatórios de {@code custos.py:120-172}: totais de
 * hoje, 7 dias, mês e período; {@code por_dia} completo e em ordem; {@code por_conversa}, {@code por_agente} e
 * {@code por_modelo} com a ordem e os campos do Python; conversa apagada com {@code apagada: true}; comparações de texto
 * de {@code criado_em} (D8); números no texto do {@code repr} do Python (D7). Portado de test_qa_custos.py.
 */
class CustosGeraisTest extends BaseDeConversas {

	/** 15/10/2026: hoje; 09/10 é 6 dias atrás (semana), 08/10 é 7 dias atrás (fora), 30/09 é o mês passado. */
	private static final LocalDateTime HOJE = LocalDateTime.of(2026, 10, 15, 12, 0, 0);

	private JsonNode custos(String query) {
		return ok(leitura("/api/custos" + query));
	}

	private static List<String> dias(JsonNode porDia) {
		var lista = new ArrayList<String>();
		porDia.forEach(d -> lista.add(d.get("dia").asString()));
		return lista;
	}

	// --- banco vazio ---

	@Test
	void ca06_14_banco_vazio_da_zeros_30_dias_zerados_e_listas_vazias() {
		relogio.definir(HOJE);
		var r = leitura("/api/custos");
		var c = ok(r);
		assertThat(chaves(c)).containsExactly("hoje", "ultimos_7_dias", "mes_atual", "periodo", "por_dia", "por_conversa",
				"por_agente", "por_modelo");
		assertThat(chaves(c.get("periodo"))).containsExactly("de", "ate", "total");
		assertThat(c.get("hoje").asDouble()).isZero();
		assertThat(c.get("ultimos_7_dias").asDouble()).isZero();
		assertThat(c.get("mes_atual").asDouble()).isZero();
		assertThat(c.get("periodo").get("total").asDouble()).isZero();
		assertThat(c.get("por_dia").size()).isEqualTo(30);
		c.get("por_dia").forEach(d -> assertThat(d.get("custo").asDouble()).isZero());
		assertThat(c.get("por_dia").get(29).get("dia").asString()).isEqualTo("2026-10-15");
		assertThat(c.get("por_dia").get(0).get("dia").asString()).isEqualTo("2026-09-16");
		assertThat(c.get("por_conversa").size()).isZero();
		assertThat(c.get("por_agente").size()).isZero();
		assertThat(c.get("por_modelo").size()).isZero();
		assertThat(compacto(r)).contains("\"hoje\":0.0,\"ultimos_7_dias\":0.0,\"mes_atual\":0.0")
			.contains("\"total\":0.0}").contains("{\"dia\":\"2026-10-15\",\"custo\":0.0}");
		// port: test_custos_banco_vazio
	}

	@Test
	void ca06_14_nenhuma_soma_da_nan_nem_infinito_com_ou_sem_dados() {
		relogio.definir(HOJE);
		var vazio = custos("");
		for (String chave : new String[] { "hoje", "ultimos_7_dias", "mes_atual" }) {
			assertThat(vazio.get(chave).isFloatingPointNumber()).as(chave).isTrue();
			assertThat(Double.isFinite(vazio.get(chave).asDouble())).as(chave).isTrue();
		}
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "claude-sonnet-5", 0.5, "2026-10-15T08:00:00");
		var r = leitura("/api/custos");
		assertThat(texto(r)).doesNotContain("NaN").doesNotContain("Infinity");
		// port: test_valores_somados_sem_nan
	}

	// --- dias ---

	@ParameterizedTest(name = "dias={0}")
	@ValueSource(ints = { 1, 7, 30, 366 })
	void ca06_14_por_dia_tem_todos_os_dias_em_ordem_sem_repetir_e_termina_hoje(int dias) {
		relogio.definir(HOJE);
		var c = custos("?dias=" + dias);
		var lista = dias(c.get("por_dia"));
		assertThat(lista).hasSize(dias).doesNotHaveDuplicates().isSorted();
		assertThat(lista.getLast()).isEqualTo(hoje().toString());
		assertThat(c.get("periodo").get("de").asString()).isEqualTo(lista.getFirst());
		assertThat(c.get("periodo").get("ate").asString()).isEqualTo(hoje().toString());
		assertThat(lista.getFirst()).isEqualTo(hoje().minusDays(dias - 1).toString());
		// port: test_custos_por_dia_tem_todos_os_dias_em_ordem
	}

	@Test
	void ca06_14_o_padrao_de_dias_e_30() {
		relogio.definir(HOJE);
		assertThat(custos("").get("por_dia").size()).isEqualTo(30);
		assertThat(custos("?dias=30").get("por_dia").size()).isEqualTo(30);
	}

	@ParameterizedTest(name = "dias={0}")
	@ValueSource(strings = { "0", "-1", "367", "abc", "1.5", "", "1e2" })
	void ca06_14_dias_invalido_da_422_no_formato_do_pydantic(String dias) {
		var r = leitura("/api/custos?dias=" + dias);
		switch (dias) {
			case "0", "-1" -> espera422(r, "greater_than_equal", MAIOR_QUE_UM, "query", "dias");
			case "367" -> espera422(r, "less_than_equal", "Input should be less than or equal to 366", "query", "dias");
			default -> espera422(r, "int_parsing", INT_PARSING, "query", "dias");
		}
		// port: test_custos_dias_invalido
	}

	@Test
	void ca06_14_a_virada_do_mes_e_do_ano_entra_no_periodo_e_nos_totais_certos() {
		relogio.definir(LocalDateTime.of(2027, 1, 2, 9, 0, 0));
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 1.0, "2026-12-31T23:59:59"); // semana (de 27/12) e período de 5 dias (de 29/12), mês passado
		uso(JID_A, c, null, "m", 2.0, "2027-01-01T00:00:00"); // mês, semana, período
		uso(JID_A, c, null, "m", 4.0, "2026-12-26T12:00:00"); // fora da semana e do período
		var d = custos("?dias=5");
		assertThat(dias(d.get("por_dia"))).containsExactly("2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02");
		assertThat(d.get("mes_atual").asDouble()).isEqualTo(2.0);
		assertThat(d.get("ultimos_7_dias").asDouble()).isEqualTo(3.0);
		assertThat(d.get("periodo").get("total").asDouble()).isEqualTo(3.0);
		assertThat(d.get("hoje").asDouble()).isZero();
		assertThat(d.get("periodo").get("de").asString()).isEqualTo("2026-12-29");
		assertThat(d.get("por_dia").get(2).get("custo").asDouble()).isEqualTo(1.0);
		assertThat(d.get("por_dia").get(3).get("custo").asDouble()).isEqualTo(2.0);
	}

	@Test
	void ca06_14_fevereiro_de_ano_bissexto_tem_o_dia_29() {
		relogio.definir(LocalDateTime.of(2028, 3, 2, 9, 0, 0));
		assertThat(dias(custos("?dias=3").get("por_dia"))).containsExactly("2028-02-29", "2028-03-01", "2028-03-02");
	}

	// --- bordas ---

	@Test
	void ca06_14_bordas_de_hoje_6_e_7_dias_atras_e_do_mes_passado_caem_nos_totais_certos() {
		relogio.definir(HOJE);
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 1.0, "2026-10-15T12:00:00"); // hoje
		uso(JID_A, c, null, "m", 2.0, "2026-10-09T12:00:00"); // 6 dias atrás: dentro da semana
		uso(JID_A, c, null, "m", 4.0, "2026-10-08T12:00:00"); // 7 dias atrás: fora
		uso(JID_A, c, null, "m", 8.0, "2026-09-30T12:00:00"); // mês passado
		var d = custos("?dias=1");
		assertThat(d.get("hoje").asDouble()).isEqualTo(1.0);
		assertThat(d.get("ultimos_7_dias").asDouble()).isEqualTo(3.0);
		assertThat(d.get("mes_atual").asDouble()).isEqualTo(7.0);
		assertThat(d.get("periodo").get("total").asDouble()).isEqualTo(1.0);
		assertThat(d.get("por_conversa").size()).isEqualTo(1);
		var conv = d.get("por_conversa").get(0);
		assertThat(conv.get("hoje").asDouble()).isEqualTo(1.0);
		assertThat(conv.get("periodo").asDouble()).isEqualTo(1.0);
		assertThat(conv.get("mes").asDouble()).isEqualTo(7.0);
		// port: test_custos_bordas_de_semana_mes_e_periodo
	}

	@Test
	void ca06_14_as_bordas_de_texto_meia_noite_inclui_e_o_segundo_anterior_nao() {
		relogio.definir(HOJE);
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 1.0, "2026-10-15T00:00:00");
		uso(JID_A, c, null, "m", 2.0, "2026-10-14T23:59:59");
		var d = custos("?dias=1");
		assertThat(d.get("hoje").asDouble()).isEqualTo(1.0);
		assertThat(d.get("periodo").get("total").asDouble()).isEqualTo(1.0);
		assertThat(d.get("por_dia").get(0).get("custo").asDouble()).isEqualTo(1.0);
	}

	@Test
	void ca06_14_uso_com_data_no_futuro_entra_nos_totais_de_texto_mas_nao_no_por_dia() {
		relogio.definir(HOJE);
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 3.0, "2026-10-16T01:00:00");
		var d = custos("");
		assertThat(d.get("hoje").asDouble()).isEqualTo(3.0);
		assertThat(d.get("ultimos_7_dias").asDouble()).isEqualTo(3.0);
		assertThat(d.get("mes_atual").asDouble()).isEqualTo(3.0);
		assertThat(d.get("periodo").get("total").asDouble()).isEqualTo(3.0);
		d.get("por_dia").forEach(x -> assertThat(x.get("custo").asDouble()).isZero());
	}

	@Test
	void ca06_14_por_dia_soma_as_linhas_do_mesmo_dia_e_deixa_os_dias_sem_uso_zerados() {
		relogio.definir(HOJE);
		long c = novaConversa(JID_A);
		long c2 = novaConversa(JID_B);
		uso(JID_A, c, null, "m", 0.25, "2026-10-13T08:00:00");
		uso(JID_B, c2, null, "m", 0.5, "2026-10-13T23:00:00");
		uso(JID_A, c, null, "m", 2.0, "2026-10-15T09:00:00");
		var d = custos("?dias=4");
		assertThat(d.get("por_dia")).hasSize(4);
		assertThat(d.get("por_dia").get(0).get("custo").asDouble()).isZero(); // 12/10
		assertThat(d.get("por_dia").get(1).get("custo").asDouble()).isEqualTo(0.75); // 13/10
		assertThat(d.get("por_dia").get(2).get("custo").asDouble()).isZero(); // 14/10
		assertThat(d.get("por_dia").get(3).get("custo").asDouble()).isEqualTo(2.0); // 15/10
	}

	@Test
	void ca06_14_uso_antes_do_periodo_so_entra_no_mes_e_na_semana_e_nao_em_agente_modelo_nem_periodo() {
		relogio.definir(HOJE);
		long agente = agente("Agente Teste");
		long c = novaConversa(JID_A);
		uso(JID_A, c, agente, "modelo-x", 5.0, "2026-10-12T10:00:00"); // 3 dias atrás
		var d = custos("?dias=1");
		assertThat(d.get("periodo").get("total").asDouble()).isZero();
		assertThat(d.get("ultimos_7_dias").asDouble()).isEqualTo(5.0);
		assertThat(d.get("mes_atual").asDouble()).isEqualTo(5.0);
		assertThat(d.get("por_agente").size()).isZero();
		assertThat(d.get("por_modelo").size()).isZero();
		// por_conversa usa min(de, mes): a linha aparece com período 0 e mês 5
		assertThat(d.get("por_conversa").size()).isEqualTo(1);
		assertThat(d.get("por_conversa").get(0).get("periodo").asDouble()).isZero();
		assertThat(d.get("por_conversa").get(0).get("mes").asDouble()).isEqualTo(5.0);
		assertThat(d.get("por_conversa").get(0).get("hoje").asDouble()).isZero();
	}

	@Test
	void ca06_14_uso_do_mes_passado_fora_do_periodo_nao_entra_em_por_conversa() {
		relogio.definir(HOJE);
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "m", 5.0, "2026-09-20T10:00:00");
		assertThat(custos("?dias=7").get("por_conversa").size()).isZero();
		assertThat(custos("?dias=40").get("por_conversa").size()).isEqualTo(1);
	}

	// --- por conversa, agente e modelo ---

	@Test
	void ca06_14_por_conversa_tem_os_campos_e_a_ordem_do_python() {
		relogio.definir(HOJE);
		long agente = agente("Agente Teste");
		long barata = novaConversa(JID_A);
		long cara = novaConversa(JID_B);
		sql("UPDATE conversa SET apelido = 'Bia', limite_diario_usd = 2.5 WHERE id = ?", cara);
		uso(JID_A, barata, agente, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_B, cara, agente, "m", 3.0, "2026-10-15T09:00:00");
		var d = custos("");
		var por = d.get("por_conversa");
		assertThat(por.size()).isEqualTo(2);
		assertThat(chaves(por.get(0))).containsExactly("conversa_id", "jid", "apelido", "hoje", "mes", "periodo",
				"limite_diario_usd", "apagada");
		assertThat(por.get(0).get("conversa_id").asLong()).as("mais caro primeiro").isEqualTo(cara);
		assertThat(por.get(0).get("jid").asString()).isEqualTo(JID_B);
		assertThat(por.get(0).get("apelido").asString()).isEqualTo("Bia");
		assertThat(por.get(0).get("limite_diario_usd").asDouble()).isEqualTo(2.5);
		assertThat(por.get(0).get("apagada").isBoolean()).isTrue();
		assertThat(por.get(0).get("apagada").asBoolean()).isFalse();
		assertThat(por.get(1).get("limite_diario_usd").isNull()).isTrue();
		assertThat(por.get(1).get("apelido").isNull()).isTrue();
		assertThat(por.get(1).get("conversa_id").asLong()).isEqualTo(barata);
	}

	@Test
	void ca06_14_por_conversa_desempata_por_periodo_depois_mes_depois_jid_depois_conversa_id() {
		relogio.definir(HOJE);
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long a1 = novaConversa(n1, JID_B, 1);
		long a2 = novaConversa(n2, JID_B, 1); // mesmo jid, outro número
		long c = novaConversa(n1, JID_A, 1);
		uso(JID_B, a1, null, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_B, a2, null, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, c, null, "m", 1.0, "2026-10-15T09:00:00");
		var por = custos("").get("por_conversa");
		assertThat(por.size()).as("a mesma pessoa em dois números são duas linhas").isEqualTo(3);
		assertThat(por.get(0).get("jid").asString()).isEqualTo(JID_A);
		assertThat(por.get(1).get("conversa_id").asLong()).isEqualTo(a1);
		assertThat(por.get(2).get("conversa_id").asLong()).isEqualTo(a2);
		// mês maior vence com o mesmo período
		uso(JID_B, a2, null, "m", 7.0, "2026-10-02T09:00:00");
		var de = custos("?dias=1").get("por_conversa");
		assertThat(de.get(0).get("conversa_id").asLong()).isEqualTo(a2);
	}

	@Test
	void ca06_14_conversa_apagada_vem_com_conversa_id_e_apelido_nulos_e_apagada_true() {
		relogio.definir(HOJE);
		long agente = agente("Agente Teste");
		long vai = novaConversa(JID_A);
		long fica = novaConversa(JID_B);
		sql("UPDATE conversa SET apelido = 'Abner' WHERE id = ?", fica);
		uso(JID_A, vai, agente, "m", 3.0, "2026-10-15T09:00:00");
		uso(JID_B, fica, agente, "m", 1.0, "2026-10-15T09:00:00");
		sql("DELETE FROM conversa WHERE id = ?", vai);
		var por = custos("").get("por_conversa");
		assertThat(por.size()).isEqualTo(2);
		assertThat(por.get(0).get("jid").asString()).isEqualTo(JID_A);
		assertThat(por.get(0).get("apagada").asBoolean()).isTrue();
		assertThat(por.get(0).get("conversa_id").isNull()).isTrue();
		assertThat(por.get(0).get("apelido").isNull()).isTrue();
		assertThat(por.get(0).get("limite_diario_usd").isNull()).isTrue();
		assertThat(por.get(1).get("apagada").asBoolean()).isFalse();
		assertThat(por.get(1).get("apelido").asString()).isEqualTo("Abner");
		// o custo da conversa apagada continua nos totais
		assertThat(custos("").get("hoje").asDouble()).isEqualTo(4.0);
		// port: test_custos_por_conversa_agente_modelo
	}

	@Test
	void ca06_14_conversa_recriada_com_o_mesmo_jid_e_outra_linha_e_uso_sem_conversa_id_conta_como_apagado() {
		relogio.definir(HOJE);
		long velha = novaConversa(JID_A);
		uso(JID_A, velha, null, "m", 2.0, "2026-10-15T09:00:00");
		sql("DELETE FROM conversa WHERE id = ?", velha);
		long nova = novaConversa(JID_A);
		uso(JID_A, nova, null, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, null, null, "m", 0.5, "2026-10-15T09:00:00");
		var por = custos("").get("por_conversa");
		assertThat(por.size()).isEqualTo(3);
		// período decrescente: a conversa apagada (2.0), a nova (1.0) e o uso sem conversa_id (0.5)
		assertThat(por.get(0).get("conversa_id").isNull()).isTrue();
		assertThat(por.get(0).get("apagada").asBoolean()).isTrue();
		assertThat(por.get(0).get("periodo").asDouble()).isEqualTo(2.0);
		assertThat(por.get(1).get("conversa_id").asLong()).isEqualTo(nova);
		assertThat(por.get(1).get("apagada").asBoolean()).isFalse();
		assertThat(por.get(2).get("conversa_id").isNull()).isTrue();
		assertThat(por.get(2).get("apagada").asBoolean()).isTrue();
		assertThat(por.get(2).get("periodo").asDouble()).isEqualTo(0.5);
	}

	@Test
	void ca06_14_por_agente_tem_nome_nulo_para_agente_apagado_e_um_grupo_para_agente_nulo() {
		relogio.definir(HOJE);
		long aid = agente("Agente Teste");
		long vai = agente("Vai Sumir");
		long c = novaConversa(JID_A);
		uso(JID_A, c, aid, "claude-sonnet-5", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, c, vai, "claude-opus-5", 3.0, "2026-10-15T09:00:00");
		uso(JID_C, c, null, "claude-haiku-4-5", 0.5, "2026-10-15T09:00:00");
		sql("DELETE FROM agente WHERE id = ?", vai);
		var por = custos("").get("por_agente");
		assertThat(por.size()).isEqualTo(3);
		assertThat(chaves(por.get(0))).containsExactly("agente_id", "nome", "periodo");
		assertThat(por.get(0).get("agente_id").asLong()).isEqualTo(vai);
		assertThat(por.get(0).get("nome").isNull()).isTrue();
		assertThat(por.get(0).get("periodo").asDouble()).isEqualTo(3.0);
		assertThat(por.get(1).get("nome").asString()).isEqualTo("Agente Teste");
		assertThat(por.get(2).get("agente_id").isNull()).isTrue();
		assertThat(por.get(2).get("nome").isNull()).isTrue();
		assertThat(por.get(2).get("periodo").asDouble()).isEqualTo(0.5);
	}

	@Test
	void ca06_14_por_agente_desempata_pelo_agente_id_com_o_nulo_primeiro() {
		relogio.definir(HOJE);
		long a1 = agente("A1");
		long a2 = agente("A2");
		long c = novaConversa(JID_A);
		uso(JID_A, c, a2, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, c, a1, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, c, null, "m", 1.0, "2026-10-15T09:00:00");
		var por = custos("").get("por_agente");
		assertThat(por.get(0).get("agente_id").isNull()).isTrue();
		assertThat(por.get(1).get("agente_id").asLong()).isEqualTo(a1);
		assertThat(por.get(2).get("agente_id").asLong()).isEqualTo(a2);
	}

	@Test
	void ca06_14_por_modelo_soma_os_tokens_como_inteiros_e_ordena_por_periodo_depois_modelo() {
		relogio.definir(HOJE);
		long c = novaConversa(JID_A);
		uso(JID_A, c, null, "claude-sonnet-5", 1.0, "2026-10-15T09:00:00", 10, 5, 3, 2, 1);
		uso(JID_A, c, null, "claude-sonnet-5", 1.0, "2026-10-14T09:00:00", 20, 15, 13, 12, 11);
		uso(JID_A, c, null, "claude-opus-5", 5.0, "2026-10-15T09:00:00", 1, 1, 1, 1, 1);
		uso(JID_A, c, null, "claude-haiku-4-5", 2.0, "2026-10-15T09:00:00", 0, 0, 0, 0, 0);
		uso(JID_A, c, null, "claude-fable-5", 2.0, "2026-10-15T09:00:00", 0, 0, 0, 0, 0);
		var por = custos("").get("por_modelo");
		assertThat(por.size()).isEqualTo(4);
		assertThat(chaves(por.get(0))).containsExactly("modelo", "periodo", "tokens_entrada", "tokens_saida",
				"tokens_cache_lido", "tokens_cache_gravado", "buscas_web");
		assertThat(por.get(0).get("modelo").asString()).isEqualTo("claude-opus-5");
		assertThat(por.get(1).get("modelo").asString()).as("empate de período: por modelo").isEqualTo("claude-fable-5");
		assertThat(por.get(2).get("modelo").asString()).isEqualTo("claude-haiku-4-5");
		var sonnet = por.get(3);
		assertThat(sonnet.get("modelo").asString()).isEqualTo("claude-sonnet-5");
		assertThat(sonnet.get("periodo").asDouble()).isEqualTo(2.0);
		assertThat(sonnet.get("tokens_entrada").isIntegralNumber()).isTrue();
		assertThat(sonnet.get("tokens_entrada").asLong()).isEqualTo(30);
		assertThat(sonnet.get("tokens_saida").asLong()).isEqualTo(20);
		assertThat(sonnet.get("tokens_cache_lido").asLong()).isEqualTo(16);
		assertThat(sonnet.get("tokens_cache_gravado").asLong()).isEqualTo(14);
		assertThat(sonnet.get("buscas_web").asLong()).isEqualTo(12);
	}

	@Test
	void ca06_14_o_total_do_periodo_e_a_soma_do_por_dia_e_dos_agentes_e_dos_modelos() {
		relogio.definir(HOJE);
		long aid = agente("Agente Teste");
		long c = novaConversa(JID_A);
		uso(JID_A, c, aid, "claude-sonnet-5", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, c, aid, "claude-opus-5", 3.0, "2026-10-10T09:00:00");
		uso(JID_C, null, null, "claude-haiku-4-5", 0.5, "2026-10-01T09:00:00", 0, 0, 0, 0, 0);
		var d = custos("");
		assertThat(d.get("periodo").get("total").asDouble()).isEqualTo(4.5);
		double somaDia = 0;
		for (JsonNode x : d.get("por_dia")) {
			somaDia += x.get("custo").asDouble();
		}
		assertThat(somaDia).isEqualTo(4.5);
		double somaModelo = 0;
		for (JsonNode x : d.get("por_modelo")) {
			somaModelo += x.get("periodo").asDouble();
		}
		assertThat(somaModelo).isEqualTo(4.5);
	}

	// --- o texto dos números (D7) ---

	@Test
	void ca06_14_os_numeros_saem_com_o_texto_do_repr_do_python_0_0005_1e_05_e_2_0() {
		relogio.definir(HOJE);
		long agente = agente("Agente Teste");
		long a = novaConversa(JID_A);
		long b = novaConversa(JID_B);
		long c = novaConversa(JID_C);
		uso(JID_A, a, agente, "m-a", 0.0005, "2026-10-15T09:00:00");
		uso(JID_B, b, agente, "m-b", 0.00001, "2026-10-14T09:00:00");
		uso(JID_C, c, agente, "m-c", 2.0, "2026-10-13T09:00:00");
		var r = leitura("/api/custos?dias=3");
		var texto = compacto(r);
		assertThat(texto).contains("\"hoje\":0.0005,");
		assertThat(texto).contains("{\"dia\":\"2026-10-15\",\"custo\":0.0005}");
		assertThat(texto).contains("{\"dia\":\"2026-10-14\",\"custo\":1e-05}");
		assertThat(texto).contains("{\"dia\":\"2026-10-13\",\"custo\":2.0}");
		assertThat(texto).contains("\"periodo\":1e-05").contains("\"periodo\":2.0").contains("\"periodo\":0.0005");
		assertThat(texto).doesNotContain("E-").doesNotContain("E+").doesNotContain("5.0E-4");
	}

	@Test
	void ca06_14_o_total_em_float_inteiro_sai_com_ponto_zero() {
		relogio.definir(HOJE);
		long a = novaConversa(JID_A);
		uso(JID_A, a, null, "m", 100, "2026-10-15T09:00:00");
		var r = leitura("/api/custos");
		assertThat(compacto(r)).contains("\"hoje\":100.0,").contains("\"mes_atual\":100.0,");
	}

	// --- acesso ---

	@Test
	void ca06_14_sem_token_da_401_token_ruim_da_401_e_a_leitura_nao_grava_auditoria() {
		espera(obter("/api/custos", null), 401, AUSENTE);
		espera(obter("/api/custos", "lixo"), 401, INVALIDO);
		leitura("/api/custos");
		assertThat(auditoriaTodas()).isEmpty();
		// port: test_custos_sem_token
	}
}
