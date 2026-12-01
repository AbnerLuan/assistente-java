package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/**
 * CA14.1 a CA14.5 (spec 14): lista de conversas, trecho da ultima mensagem, detalhe, pagina de mensagens e mudanca de estado
 * pelo painel. Portado de test_spec04_atendimento.py (test_api_*), test_spec39_lista_aguardando.py, test_spec31_historico.py e
 * test_spec06_ia_respondendo.py (test_post_estado_*, test_detalhe_traz_os_pedidos_reais, test_painel_devolver_a_ia_*).
 */
class ConversasDoPainelTest extends BaseDoPainelDoAtendimento {

	private static final List<String> CHAVES_DA_LISTA = List.of("conversa_id", "numero_id", "numero_apelido", "jid", "nome", "estado",
			"ultimo_cliente_em", "ultimo_humano_em", "aguardando_humano_desde", "ultima_mensagem_em", "bloqueado", "ia_desligada", "ultima_mensagem");

	private List<Long> ids(String consulta) {
		var r = get("/conversas" + consulta);
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		var l = new ArrayList<Long>();
		r.json().forEach(c -> l.add(c.get("conversa_id").asLong()));
		return l;
	}

	// --- CA14.1 ---

	@Test
	void ca14_1_item_traz_as_chaves_na_ordem_e_bloqueado_booleano() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "Zé Ñandu");
		mensagem(c, "user", "oi", "2026-10-12T09:00:00", "W1");
		var r = get("/conversas");
		assertThat(r.status()).isEqualTo(200);
		var esperadas = new ArrayList<>(CHAVES_DA_LISTA);
		esperadas.add("nao_lida");
		assertThat(chaves(r.json().get(0))).containsExactlyElementsOf(esperadas);
		assertThat(r.json().get(0).get("nao_lida").isBoolean()).isTrue();
		assertThat(r.json().get(0).get("bloqueado").isBoolean()).isTrue();
		assertThat(r.json().get(0).get("numero_apelido").asString()).isEqualTo("João - Vendas");
		assertThat(r.corpo()).contains("\"nome\":\"Zé Ñandu\"");
	}

	@Test
	void ca14_1_conversa_de_agente_nao_aparece() {
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ativo, criado_em, atualizado_em) VALUES ('ag', 'p', 'm', 1, "
				+ "'2026-10-01T00:00:00', '2026-10-01T00:00:00')").update();
		long agente = jdbc.sql("SELECT max(id) FROM agente").query(Long.class).single();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, autorizada, criada_em) VALUES (?, ?, "
				+ "'individual', 'AGENTE', ?, 1, '2026-10-01T00:00:00')").params(numA, CLI2, agente).update();
		long c = conversaDoAtendimento(numA, CLI, "ia", "Ana");
		assertThat(ids("")).containsExactly(c);
	}

	@Test
	void ca14_1_ordem_por_ultima_mensagem_ou_criacao_e_depois_id_desc() {
		long a = conversaDoAtendimento(numA, CLI, "ia", "A");
		long b = conversaDoAtendimento(numA, CLI2, "ia", "B");
		long c = conversaDoAtendimento(numA, CLI3, "ia", "C");
		jdbc.sql("UPDATE conversa SET ultima_mensagem_em = '2026-10-05T10:00:00' WHERE id = ?").param(a).update();
		jdbc.sql("UPDATE conversa SET ultima_mensagem_em = '2026-10-04T10:00:00' WHERE id = ?").param(b).update();
		// c sem ultima_mensagem_em: vale criada_em = 2026-10-01
		assertThat(ids("")).containsExactly(a, b, c);
	}

	@Test
	void ca14_1_paginacao_com_empate_de_horario_nao_repete_nem_pula() {
		// port: test_api_paginacao_com_empate_de_horario
		var todas = new ArrayList<Long>();
		for (int i = 0; i < 7; i++) {
			long c = conversaDoAtendimento(numA, "554299999010" + i + SUFIXO, "ia", "N" + i);
			jdbc.sql("UPDATE conversa SET ultima_mensagem_em = '2026-10-05T10:00:00' WHERE id = ?").param(c).update();
			todas.add(c);
		}
		var vistas = new ArrayList<Long>();
		Long ate = null;
		for (int pagina = 0; pagina < 10; pagina++) {
			var p = ids("?limite=3" + (ate == null ? "" : "&antes_de=" + ate));
			if (p.isEmpty()) {
				break;
			}
			vistas.addAll(p);
			ate = p.getLast();
		}
		assertThat(vistas).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(todas);
		assertThat(vistas).isSortedAccordingTo(java.util.Comparator.reverseOrder());
	}

	@Test
	void ca14_1_antes_de_inexistente_da_lista_vazia() {
		conversaDoAtendimento(numA, CLI, "ia", "A");
		var r = get("/conversas?antes_de=99999");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("[]");
	}

	@Test
	void ca14_1_estado_aguardando_so_humano_com_espera_sem_vazar_entre_numeros() {
		// CA39.1 / port: test_spec39_lista_aguardando
		long a1 = conversaDoAtendimento(numA, CLI, "humano", "A1");
		aguardando(a1, "2026-10-12T09:00:00", "pediu humano", 0);
		long a2 = conversaDoAtendimento(numA, CLI2, "humano", "A2"); // humano sem espera
		long b1 = conversaDoAtendimento(numB, CLI, "humano", "B1");
		aguardando(b1, "2026-10-12T09:30:00", "x", 0);
		long ia = conversaDoAtendimento(numA, CLI3, "ia", "IA");
		assertThat(ids("?estado=aguardando")).containsExactlyInAnyOrder(a1, b1);
		assertThat(ids("?estado=aguardando&numero_id=" + numA)).containsExactly(a1);
		assertThat(ids("?estado=humano&numero_id=" + numA)).containsExactlyInAnyOrder(a1, a2);
		assertThat(ids("?estado=ia")).containsExactly(ia);
	}

	@Test
	void ca14_1_busca_acha_sem_acento_e_literal_para_percent_underscore_e_barra() {
		long ze = conversaDoAtendimento(numA, CLI, "ia", "Zé");
		long pct = conversaDoAtendimento(numA, CLI2, "ia", "100% certo");
		long und = conversaDoAtendimento(numA, CLI3, "ia", "a_b");
		long barra = conversaDoAtendimento(numA, "5542999990004" + SUFIXO, "ia", "c\\d");
		long normal = conversaDoAtendimento(numA, "5542999990005" + SUFIXO, "ia", "axb");
		assertThat(ids("?busca=ze")).contains(ze);
		assertThat(ids("?busca=%25")).containsExactly(pct);
		assertThat(ids("?busca=_")).containsExactly(und);
		assertThat(ids("?busca=%5C")).containsExactly(barra);
		assertThat(ids("?busca=5542999990005")).containsExactly(normal);
	}

	/** CAU5.17.1: o que é só número de telefone também é comparado, sem a pontuação, com o jid. */
	@Test
	void cau5_17_1_busca_por_telefone_ignora_a_pontuacao_e_so_vale_para_numero() {
		long a = conversaDoAtendimento(numA, "5585984662609" + SUFIXO, "ia", "Ana");
		long b = conversaDoAtendimento(numA, "5585984661111" + SUFIXO, "ia", "Beto");
		long c = conversaDoAtendimento(numA, "5542999990004" + SUFIXO, "ia", "Caio 2609");
		// contato antigo, sem o 9 depois do DDD: "(85) 98466-2609" também o acha, e o inverso
		long antigo = conversaDoAtendimento(numA, "558584662610" + SUFIXO, "ia", "Antigo");
		assertThat(ids("?busca=" + java.net.URLEncoder.encode("(85) 98466-2610", java.nio.charset.StandardCharsets.UTF_8))).containsExactly(antigo);
		assertThat(ids("?busca=" + java.net.URLEncoder.encode("(85) 8466-2609", java.nio.charset.StandardCharsets.UTF_8))).containsExactly(a);
		assertThat(ids("?busca=" + java.net.URLEncoder.encode("(85) 98466-2609", java.nio.charset.StandardCharsets.UTF_8))).containsExactly(a);
		assertThat(ids("?busca=" + java.net.URLEncoder.encode("+55 85 98466", java.nio.charset.StandardCharsets.UTF_8))).containsExactlyInAnyOrder(a, b);
		assertThat(ids("?busca=" + java.net.URLEncoder.encode("85.98466.1111", java.nio.charset.StandardCharsets.UTF_8))).containsExactly(b);
		// o número digitado também acha pelo apelido, como antes
		assertThat(ids("?busca=2609")).containsExactlyInAnyOrder(a, c);
		// só pontuação não vira busca por dígitos (não casa com tudo)
		assertThat(ids("?busca=" + java.net.URLEncoder.encode("() -", java.nio.charset.StandardCharsets.UTF_8))).isEmpty();
		// com letra no termo, os dígitos não entram: "Ana 99" não acha pelo jid
		assertThat(ids("?busca=" + java.net.URLEncoder.encode("ana 85", java.nio.charset.StandardCharsets.UTF_8))).isEmpty();
	}

	@Test
	void ca14_1_busca_de_101_caracteres_da_422_string_too_long_e_so_espacos_e_sem_filtro() {
		conversaDoAtendimento(numA, CLI, "ia", "A");
		var r = get("/conversas?busca=" + "a".repeat(101));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).containsExactly("string_too_long");
		assertThat(get("/conversas?busca=100%20").status()).isEqualTo(200);
		assertThat(ids("?busca=%20%20%20")).hasSize(1);
		assertThat(get("/conversas?busca=" + "a".repeat(100)).status()).isEqualTo(200);
	}

	@Test
	void ca14_1_estado_talvez_da_422_com_dois_erros_literal() {
		var r = get("/conversas?estado=talvez");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).containsExactly("literal_error", "literal_error");
		assertThat(r.json().get("detail").get(0).get("loc").toString())
				.isEqualTo("[\"query\",\"estado\",\"literal['ia','humano','silenciada']\"]");
		assertThat(r.json().get("detail").get(1).get("loc").toString()).isEqualTo("[\"query\",\"estado\",\"literal['aguardando']\"]");
	}

	@ParameterizedTest
	@ValueSource(strings = {"?limite=0", "?limite=201", "?numero_id=abc", "?antes_de=0", "?numero_id=0", "?antes_de=abc"})
	void ca14_1_erros_de_query_dao_422(String consulta) {
		assertThat(get("/conversas" + consulta).status()).isEqualTo(422);
	}

	@Test
	void ca14_1_numero_id_invalido_da_int_parsing() {
		var r = get("/conversas?numero_id=abc");
		assertThat(r.tipos422()).containsExactly("int_parsing");
	}

	@Test
	void ca14_1_limite_padrao_50_e_maximo_200() {
		for (int i = 0; i < 55; i++) {
			conversaDoAtendimento(numA, String.format("55429999950%02d", i) + SUFIXO, "ia", "N" + i);
		}
		assertThat(ids("")).hasSize(50);
		assertThat(ids("?limite=200")).hasSize(55);
	}

	@Test
	void ca14_1_bloqueado_vem_true_so_no_numero_do_bloqueio() {
		long a = conversaDoAtendimento(numA, CLI, "ia", "A");
		long b = conversaDoAtendimento(numB, CLI, "ia", "B");
		bloquearNoBanco(numA, CLI);
		var json = get("/conversas").json();
		for (JsonNode c : json) {
			assertThat(c.get("bloqueado").asBoolean()).isEqualTo(c.get("conversa_id").asLong() == a);
		}
		assertThat(b).isNotEqualTo(a);
	}

	// --- CA14.2 ---

	private String trecho(String papel, String conteudo) {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		mensagem(c, papel, conteudo, "2026-10-12T09:00:00", "W1");
		return get("/conversas").json().get(0).get("ultima_mensagem").asString();
	}

	@Test
	void ca14_2_marcador_so_na_mensagem_do_cliente_e_espacos_juntos() {
		assertThat(trecho("user", "[imagem] foto")).isEqualTo("[imagem] foto");
	}

	@Test
	void ca14_2_espacos_unicode_sao_juntados() {
		assertThat(trecho("user", "a \u00a0\t\n b\u2003c")).isEqualTo("a b c");
	}

	@Test
	void ca14_2_120_pontos_de_codigo_ficam_e_121_vira_119_mais_reticencias() {
		assertThat(trecho("user", "x".repeat(120))).isEqualTo("x".repeat(120));
		jdbc.sql("DELETE FROM conversa").update();
		assertThat(trecho("user", "x".repeat(121))).isEqualTo("x".repeat(119) + "…");
	}

	@Test
	void ca14_2_corte_em_emoji_conta_por_ponto_de_codigo_e_faz_rstrip() {
		String texto = "a ".repeat(60) + EMOJI.repeat(5); // passa de 120
		String t = trecho("user", texto);
		assertThat(t).endsWith("…").doesNotContain(" …");
		assertThat(t.codePointCount(0, t.length())).isLessThanOrEqualTo(120);
	}

	@Test
	void ca14_2_texto_digitado_com_marcador_continua_texto() {
		// CA04: o painel escapa o marcador digitado; o trecho nao ganha marcador a mais
		String t = trecho("user", "\\[imagem] x");
		assertThat(t).doesNotStartWith("[imagem] [imagem]");
	}

	// --- CA14.3 ---

	@Test
	void ca14_3_detalhe_tem_o_formato_da_d8() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "Zé Ñandu");
		mensagem(c, "user", "oi", "2026-10-12T09:00:00", "W1");
		semearEvento(c, "estado", "ia", "humano", "painel", "{\"a\": 1}", "2026-10-12T09:01:00");
		semearPedido(c, "p1", "real", "2026-10-12T09:00:10", "2026-10-12T09:00:12", null, null);
		var r = get("/conversas/" + c);
		assertThat(r.status()).isEqualTo(200);
		var esperado = new ArrayList<>(CHAVES_DA_LISTA);
		esperado.addAll(List.of("motivo_transferencia", "pedidos", "mensagens", "mensagens_anteriores", "eventos", "nao_lida"));
		assertThat(chaves(r.json())).containsExactlyElementsOf(esperado);
		assertThat(chaves(r.json().get("pedidos").get(0))).containsExactly("id", "iniciado_em", "concluido_em", "acao", "motivo",
				"mensagem_cliente", "erro", "http_status", "duracao_ms", "enviadas", "descartada_motivo", "provedor", "mensagens");
		assertThat(chaves(r.json().get("eventos").get(0))).containsExactly("id", "tipo", "de", "para", "origem", "criado_em", "dados");
		assertThat(chaves(r.json().get("mensagens").get(0))).containsExactly("id", "papel", "tipo", "texto", "autor_nome", "criado_em",
				"imagem", "origem_envio", "pedido_id");
		assertThat(r.json().get("eventos").get(0).get("dados").get("a").asInt()).isEqualTo(1);
	}

	@Test
	void ca14_3_marca_automatica_enviando_sai_null() {
		long c = conversaDoAtendimento(numA, CLI, "humano", "A");
		aguardando(c, "2026-10-12T09:00:00", "enviando: transferencia em curso", 0);
		assertThat(get("/conversas/" + c).json().get("motivo_transferencia").isNull()).isTrue();
	}

	@Test
	void ca14_3_pedidos_so_reais_os_50_mais_novos_com_mensagens_do_json() {
		// port: test_detalhe_traz_os_pedidos_reais
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		for (int i = 0; i < 55; i++) {
			semearPedido(c, "p" + i, "real", "2026-10-12T09:%02d:00".formatted(i % 60), "2026-10-12T09:59:00", null, null);
		}
		semearPedido(c, "sombra1", "sombra", "2026-10-12T09:00:00", "2026-10-12T09:00:01", null, null);
		jdbc.sql("UPDATE atendimento_pedido SET mensagens_json = '[\"oi\"]' WHERE pedido_id = 'p54'").update();
		var pedidos = get("/conversas/" + c).json().get("pedidos");
		assertThat(pedidos.size()).isEqualTo(50);
		assertThat(pedidos.get(0).get("mensagens").get(0).asString()).isEqualTo("oi");
		assertThat(pedidos.get(1).get("mensagens").size()).isZero();
	}

	@Test
	void ca14_3_mensagens_anteriores_false_com_100_e_true_com_101() {
		// CA31.4 / port: test_spec31_historico
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		for (int i = 0; i < 100; i++) {
			mensagem(c, "user", "m" + i, "2026-10-12T09:00:00", null);
		}
		var r = get("/conversas/" + c).json();
		assertThat(r.get("mensagens").size()).isEqualTo(100);
		assertThat(r.get("mensagens_anteriores").asBoolean()).isFalse();
		mensagem(c, "user", "m100", "2026-10-12T09:00:00", null);
		r = get("/conversas/" + c).json();
		assertThat(r.get("mensagens").size()).isEqualTo(100);
		assertThat(r.get("mensagens_anteriores").asBoolean()).isTrue();
		assertThat(r.get("mensagens").get(99).get("texto").asString()).isEqualTo("m100"); // cronologica
	}

	@Test
	void ca14_3_eventos_os_100_ultimos_em_ordem_cronologica_e_dados_vazio_se_nulo() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		for (int i = 0; i < 105; i++) {
			semearEvento(c, "estado", "ia", "humano", "painel", "{}", "2026-10-12T09:00:00");
		}
		var ev = get("/conversas/" + c).json().get("eventos");
		assertThat(ev.size()).isEqualTo(100);
		assertThat(ev.get(0).get("id").asLong()).isLessThan(ev.get(99).get("id").asLong());
		assertThat(ev.get(0).get("dados").size()).isZero();
	}

	@Test
	void ca14_3_mensagem_imagem_so_com_wa_msg_id_e_origem_envio_so_na_mesma_conversa() {
		// CA25.12
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		long outra = conversaDoAtendimento(numA, CLI2, "ia", "B");
		long m1 = mensagem(c, "user", "[imagem] foto", "2026-10-12T09:00:00", "WA1");
		mensagem(c, "user", "[imagem] sem id", "2026-10-12T09:00:01", null);
		long m3 = mensagem(c, "atendente", "do painel", "2026-10-12T09:00:02", "WA3");
		reservar(CH1, c, numA, "x".repeat(64), "enviado", "2026-10-12T09:00:02");
		jdbc.sql("UPDATE atendimento_envio_painel SET mensagem_id = ? WHERE chave = ?").params(m3, CH1).update();
		long m4 = mensagem(outra, "atendente", "de outra", "2026-10-12T09:00:03", "WA4");
		reservar(CH2, c, numA, "y".repeat(64), "enviado", "2026-10-12T09:00:03");
		jdbc.sql("UPDATE atendimento_envio_painel SET mensagem_id = ? WHERE chave = ?").params(m4, CH2).update();
		var msgs = get("/conversas/" + c).json().get("mensagens");
		assertThat(msgs.get(0).get("imagem").asBoolean()).isTrue();
		assertThat(msgs.get(0).get("tipo").asString()).isEqualTo("imagem");
		assertThat(msgs.get(1).get("imagem").asBoolean()).isFalse();
		assertThat(msgs.get(2).get("origem_envio").asString()).isEqualTo("painel");
		assertThat(get("/conversas/" + outra).json().get("mensagens").get(0).get("origem_envio").isNull())
				.as("reserva de outra conversa nao marca").isTrue();
		assertThat(m1).isPositive();
	}

	@Test
	void ca14_3_404_conversa_inexistente_ou_sem_linha_no_atendimento() {
		assertThat(get("/conversas/9999").detail()).isEqualTo("Conversa de atendimento não encontrada");
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, ?, 'individual', 'MODULO', NULL, 'atendimento', 1, '2026-10-01T00:00:00')").params(numA, CLI).update();
		long sem = conversaId(numA, CLI);
		var r = get("/conversas/" + sem);
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("Conversa de atendimento não encontrada");
	}

	@Test
	void ca14_3_limite_501_da_422_less_than_equal() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		var r = get("/conversas/" + c + "?limite=501");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).containsExactly("less_than_equal");
		assertThat(get("/conversas/" + c + "?limite=500").status()).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "abc", "99999999999999999999", "-1"})
	void ca14_3_id_invalido_da_422(String id) {
		assertThat(get("/conversas/" + id).status()).isEqualTo(422);
	}

	// --- CA14.4 ---

	@Test
	void ca14_4_seguir_proximo_percorre_tudo_sem_repetir() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		long outra = conversaDoAtendimento(numA, CLI2, "ia", "B");
		mensagem(outra, "user", "alheia", "2026-10-12T09:00:00", null);
		var todas = new ArrayList<Long>();
		for (int i = 0; i < 25; i++) {
			todas.add(mensagem(c, "user", "m" + i, "2026-10-12T09:00:00", null));
		}
		var vistas = new ArrayList<Long>();
		Long proximo = null;
		do {
			var r = get("/conversas/" + c + "/mensagens?limite=10" + (proximo == null ? "" : "&antes_de=" + proximo));
			assertThat(r.status()).isEqualTo(200);
			assertThat(chaves(r.json())).containsExactly("mensagens", "proximo");
			var pagina = new ArrayList<Long>();
			r.json().get("mensagens").forEach(m -> pagina.add(m.get("id").asLong()));
			assertThat(pagina).isSorted();
			vistas.addAll(0, pagina);
			proximo = r.json().get("proximo").isNull() ? null : r.json().get("proximo").asLong();
		}
		while (proximo != null);
		assertThat(vistas).containsExactlyElementsOf(todas);
	}

	@Test
	void ca14_4_proximo_null_quando_a_pagina_nao_veio_cheia_e_padrao_100() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		for (int i = 0; i < 3; i++) {
			mensagem(c, "user", "m" + i, "2026-10-12T09:00:00", null);
		}
		assertThat(get("/conversas/" + c + "/mensagens").json().get("proximo").isNull()).isTrue();
		assertThat(get("/conversas/" + c + "/mensagens?limite=3").json().get("proximo").isNull()).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = {"?limite=201", "?limite=0", "?antes_de=0"})
	void ca14_4_erros_de_query_422(String consulta) {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		assertThat(get("/conversas/" + c + "/mensagens" + consulta).status()).isEqualTo(422);
	}

	@Test
	void ca14_4_404_e_id_invalido() {
		assertThat(get("/conversas/9999/mensagens").status()).isEqualTo(404);
		assertThat(get("/conversas/0/mensagens").status()).isEqualTo(422);
		assertThat(get("/conversas/abc/mensagens").status()).isEqualTo(422);
	}

	// --- CA14.5 ---

	@Test
	void ca14_5_devolver_a_ia_limpa_a_espera_tira_da_fila_e_nao_envia_nada_ao_cliente() {
		// port: test_painel_devolver_a_ia_nao_envia_nada_ao_cliente, test_post_estado_ia_limpa_aguardando
		long c = conversaDoAtendimento(numA, CLI, "humano", "A");
		aguardando(c, "2026-10-12T09:00:00", "pediu humano", 1);
		var r = estadoPelo(c, "ia");
		assertThat(r.status()).isEqualTo(200);
		assertThat(chaves(r.json())).containsExactlyElementsOf(CHAVES_DA_LISTA);
		assertThat(r.json().get("estado").asString()).isEqualTo("ia");
		assertThat(r.json().get("aguardando_humano_desde").isNull()).isTrue();
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
		assertThat(envios()).isEmpty();
		assertThat(eventos(c)).anyMatch(e -> "painel".equals(e.get("origem")));
	}

	@Test
	void ca14_5_mesmo_estado_de_novo_da_200_sem_evento_novo() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		assertThat(estadoPelo(c, "humano").status()).isEqualTo(200);
		int antes = eventos(c).size();
		assertThat(estadoPelo(c, "humano").status()).isEqualTo(200);
		assertThat(eventos(c)).hasSize(antes);
	}

	@Test
	void ca14_5_humano_nos_modos_reais_zera_o_responder_em() {
		config(numA, "modo", "ia_primeiro");
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = '2026-10-12T10:00:30' WHERE conversa_id = ?").param(c).update();
		estadoPelo(c, "humano");
		assertThat(linhaDe(c).get("responder_em")).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {"\"voltar\"", "null", "1", "\"IA\"", "\"aguardando\""})
	void ca14_5_estado_fora_da_lista_da_422_literal_error(String valor) {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		var r = post("/conversas/" + c + "/estado", "{\"estado\":" + valor + "}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422().getFirst()).isIn("literal_error");
		assertThat(r.msgs422().getFirst()).isEqualTo("Input should be 'ia', 'humano' or 'silenciada'");
		assertThat(r.corpo()).doesNotContain("\"input\"");
	}

	@Test
	void ca14_5_conversa_sem_linha_no_atendimento_da_404() {
		assertThat(estadoPelo(9999, "ia").detail()).isEqualTo("Conversa de atendimento não encontrada");
	}

	@Test
	void ca14_5_contato_bloqueado_nao_vai_para_ia_nem_humano_mas_silenciada_passa() {
		long c = conversaDoAtendimento(numA, CLI, "silenciada", "A");
		bloquearNoBanco(numA, CLI);
		for (String e : List.of("ia", "humano")) {
			var r = estadoPelo(c, e);
			assertThat(r.status()).isEqualTo(422);
			assertThat(r.detail()).isEqualTo("contato bloqueado neste número: desbloqueie antes de mudar o estado");
		}
		assertThat(estadoPelo(c, "silenciada").status()).isEqualTo(200);
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
	}

	@org.junit.jupiter.params.provider.ValueSource(strings = {"[]", "\"x\"", ""})
	@ParameterizedTest
	void ca14_5_corpo_que_nao_e_objeto_da_422(String corpo) {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		assertThat(post("/conversas/" + c + "/estado", corpo == null ? "" : corpo).status()).isEqualTo(422);
	}
}
