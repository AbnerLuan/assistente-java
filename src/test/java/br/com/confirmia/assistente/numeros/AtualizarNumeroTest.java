package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** CA02.7: PATCH /api/numeros/{id} (PESSOAL; o do outro perfil está no PerfilDeNumeros*Test). */
class AtualizarNumeroTest extends NumerosComEvolution {

	@Test
	void ca02_7_muda_so_os_campos_enviados_e_devolve_o_numero_sem_bot_lid() {
		long id = semearNumero("b", "B", 0, 1, "conectado", "2026-10-12T09:00:00", "5500000000002");
		jdbc.sql("UPDATE numero SET bot_lid = '999@lid' WHERE id = ?").param(id).update();
		var antes = linha(id);

		var r = patch(id, corpoJson("apelido", "  Vendas  "));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var c = corpo(r);
		assertThat(c.propertyNames()).containsExactlyInAnyOrderElementsOf(CHAVES_DO_NUMERO);
		assertThat(c.get("apelido").asString()).isEqualTo("Vendas");
		assertThat(c.get("ativo").asBoolean()).isTrue();
		assertThat(c.has("bot_lid")).isFalse();
		assertThat(c.has("webhook_sincronizado")).isFalse();
		var depois = linha(id);
		var esperado = new java.util.LinkedHashMap<>(antes);
		esperado.put("apelido", "Vendas");
		assertThat(depois).isEqualTo(esperado);
		assertThat(evo.pedidos()).isEmpty();
		// port: test_patch_numero_ok
	}

	@Test
	void ca02_7_ativo_vira_0_ou_1_e_volta() {
		long id = semearNumero("b");
		var r = patch(id, corpoJson("ativo", false));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ativo").isBoolean()).isTrue();
		assertThat(corpo(r).get("ativo").asBoolean()).isFalse();
		assertThat(linha(id).get("ativo")).isEqualTo(0);
		r = patch(id, corpoJson("ativo", true));
		assertThat(corpo(r).get("ativo").asBoolean()).isTrue();
		assertThat(linha(id).get("ativo")).isEqualTo(1);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = { "123|123@lid", "123@lid|123@lid", "  123@lid  |123@lid", "123\\n|123@lid",
			"\\u00a0123|123@lid", "1|1@lid" })
	void ca02_7_bot_lid_e_normalizado_com_o_lid_depois_do_strip(String enviado, String gravado) {
		long id = semearNumero("b");
		String valor = enviado.replace("\\n", "\n").replace("\\u00a0", " ");
		var r = patch(id, corpoJson("bot_lid", valor));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(linha(id).get("bot_lid")).isEqualTo(gravado);
		assertThat(texto(r)).doesNotContain("@lid");
	}

	@Test
	void ca02_7_bot_lid_com_30_digitos_passa_e_null_tira_o_lid() {
		long id = semearNumero("b");
		assertThat(status(patch(id, corpoJson("bot_lid", "7".repeat(30))))).isEqualTo(200);
		assertThat(linha(id).get("bot_lid")).isEqualTo("7".repeat(30) + "@lid");
		assertThat(status(patch(id, "{\"bot_lid\":null}"))).isEqualTo(200);
		assertThat(linha(id).get("bot_lid")).isNull();
	}

	@Test
	void ca02_7_patch_vazio_nao_muda_nada_e_repetir_da_a_mesma_resposta() {
		long id = semearNumero("b");
		jdbc.sql("UPDATE numero SET bot_lid = '5@lid' WHERE id = ?").param(id).update();
		var antes = linha(id);
		var p1 = patch(id, "{}");
		var p2 = patch(id, "{}");
		assertThat(status(p1)).as(texto(p1)).isEqualTo(200);
		assertThat(status(p2)).isEqualTo(200);
		var primeira = texto(p1);
		var segunda = texto(p2);
		assertThat(segunda).isEqualTo(primeira);
		assertThat(linha(id)).isEqualTo(antes);
		var r = patch(id, corpoJson("apelido", "Novo"));
		var repetida = patch(id, corpoJson("apelido", "Novo"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(status(repetida)).isEqualTo(200);
		assertThat(texto(repetida)).isEqualTo(texto(r));
	}

	@Test
	void ca02_7_todos_os_campos_de_uma_vez() {
		long agente = semearAgente(1);
		long id = semearNumero("b");
		var r = patch(id, "{\"apelido\":\"Tudo\",\"ativo\":false,\"bot_lid\":\"42\",\"destino_padrao\":{\"tipo\":\"AGENTE\",\"id\":"
				+ agente + "}}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var linha = linha(id);
		assertThat(linha).containsEntry("apelido", "Tudo").containsEntry("ativo", 0).containsEntry("bot_lid", "42@lid")
			.containsEntry("destino_padrao_tipo", "AGENTE");
	}

	@Test
	void ca02_7_numero_inexistente_da_404_inclusive_o_maior_id_valido() {
		espera(patch(987654, corpoJson("apelido", "x")), 404, "Número não encontrado");
		espera(patch(MAIOR_INTEGER, corpoJson("apelido", "x")), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
		// port: test_patch_e_sincronizar_numero_inexistente
	}

	@Test
	void ca02_7_id_no_maior_integer_do_sqlite_funciona() {
		jdbc.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (?, 'grande', 'G', '2026-10-01T00:00:00')")
			.param(MAIOR_INTEGER).update();
		var r = patch(MAIOR_INTEGER, corpoJson("apelido", "Grande"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("id").asLong()).isEqualTo(MAIOR_INTEGER);
		assertThat(corpo(r).get("apelido").asString()).isEqualTo("Grande");
	}

	@Test
	void ca02_7_o_principal_aceita_apelido_e_ativo_mas_continua_principal() {
		var r = patch(idDoPrincipal, corpoJson("apelido", "Meu número", "ativo", false));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("principal").asBoolean()).isTrue();
		assertThat(linha(idDoPrincipal)).containsEntry("principal", 1).containsEntry("instancia", "teste");
	}

	@Test
	void ca02_7_apelido_com_unicode_e_emoji_volta_igual() {
		long id = semearNumero("b");
		String apelido = "Zé ✅ 📱 مرحبا ção";
		var r = patch(id, corpoJson("apelido", apelido));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("apelido").asString()).isEqualTo(apelido);
		assertThat(linha(id).get("apelido")).isEqualTo(apelido);
	}
}
