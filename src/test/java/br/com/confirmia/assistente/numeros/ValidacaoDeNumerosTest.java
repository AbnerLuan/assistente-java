package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA02.4 (D3): o 422 de corpo e de caminho sai como o handler erro_de_validacao do Python (main.py:235-244): cada
 * item tem só loc, msg e type, sem input, ctx nem url. Os valores de type/loc/msg foram capturados do pydantic 2.13.5
 * e do FastAPI 0.141.1 (o venv do repo Python); o ctx da tabela é só documentação e não é conferido.
 */
class ValidacaoDeNumerosTest extends NumerosComEvolution {

	private static final String PADRAO_INSTANCIA = "String should match pattern '^[a-z0-9_-]{1,40}$'";
	private static final String CTX_INSTANCIA = "{\"pattern\":\"^[a-z0-9_-]{1,40}$\"}";
	private static final String PADRAO_LID = "String should match pattern '^[0-9]{1,30}(@lid)?$'";
	private static final String CTX_LID = "{\"pattern\":\"^[0-9]{1,30}(@lid)?$\"}";
	private static final String STRING = "Input should be a valid string";
	private static final String CURTO = "String should have at least 1 character";
	private static final String LONGO = "String should have at most 100 characters";
	private static final String MAIOR_QUE_UM = "Input should be greater than or equal to 1";
	private static final String MENOR_QUE_MAX = "Input should be less than or equal to 9223372036854775807";
	private static final String DICIONARIO = "Input should be a valid dictionary or object to extract fields from";

	private static Arguments caso(String nome, String corpo, String tipo, String msg, String ctx, String loc) {
		return Arguments.of(nome, corpo, tipo, msg, ctx, loc);
	}

	static Stream<Arguments> corposDoPost() {
		return Stream.of(
				caso("instancia com maiuscula", corpoJson("instancia", "Teste", "apelido", "A"),
						"string_pattern_mismatch", PADRAO_INSTANCIA, CTX_INSTANCIA, "body,instancia"),
				caso("instancia com 41 caracteres", corpoJson("instancia", "a".repeat(41), "apelido", "A"),
						"string_pattern_mismatch", PADRAO_INSTANCIA, CTX_INSTANCIA, "body,instancia"),
				caso("instancia vazia", corpoJson("instancia", "", "apelido", "A"), "string_pattern_mismatch",
						PADRAO_INSTANCIA, CTX_INSTANCIA, "body,instancia"),
				caso("instancia com espaco", corpoJson("instancia", "b c", "apelido", "A"),
						"string_pattern_mismatch", PADRAO_INSTANCIA, CTX_INSTANCIA, "body,instancia"),
				caso("instancia com quebra de linha no fim", corpoJson("instancia", "b\n", "apelido", "A"),
						"string_pattern_mismatch", PADRAO_INSTANCIA, CTX_INSTANCIA, "body,instancia"),
				caso("instancia nula", corpoJson("instancia", null, "apelido", "A"), "string_type", STRING, null,
						"body,instancia"),
				caso("instancia numero", corpoJson("instancia", 123, "apelido", "A"), "string_type", STRING, null,
						"body,instancia"),
				caso("instancia ausente", corpoJson("apelido", "A"), "missing", "Field required", null,
						"body,instancia"),
				caso("apelido so com espacos", corpoJson("instancia", "b", "apelido", "   "), "string_too_short", CURTO,
						"{\"min_length\":1}", "body,apelido"),
				caso("apelido so com espaco inseparavel e ideografico",
						corpoJson("instancia", "b", "apelido", " 　"), "string_too_short", CURTO,
						"{\"min_length\":1}", "body,apelido"),
				caso("apelido com 101 caracteres", corpoJson("instancia", "b", "apelido", "a".repeat(101)),
						"string_too_long", LONGO, "{\"max_length\":100}", "body,apelido"),
				caso("apelido com 101 emojis (conta pontos de codigo)",
						corpoJson("instancia", "b", "apelido", "😀".repeat(101)), "string_too_long", LONGO,
						"{\"max_length\":100}", "body,apelido"),
				caso("apelido nulo", corpoJson("instancia", "b", "apelido", null), "string_type", STRING, null,
						"body,apelido"),
				caso("apelido numero", corpoJson("instancia", "b", "apelido", 5), "string_type", STRING, null,
						"body,apelido"),
				caso("destino sem tipo", corpoJson("instancia", "b", "apelido", "A", "destino_padrao", Map.of("id", 1)),
						"missing", "Field required", null, "body,destino_padrao,tipo"),
				caso("destino com id zero",
						corpoJson("instancia", "b", "apelido", "A", "destino_padrao", Map.of("tipo", "AGENTE", "id", 0)),
						"greater_than_equal", MAIOR_QUE_UM, "{\"ge\":1}", "body,destino_padrao,id"),
				caso("destino com id acima do maior INTEGER",
						corpoJson("instancia", "b", "apelido", "A", "destino_padrao",
								Map.of("tipo", "AGENTE", "id", new java.math.BigInteger("9223372036854775808"))),
						"less_than_equal", MENOR_QUE_MAX, "{\"le\":9223372036854775807}", "body,destino_padrao,id"),
				caso("destino como texto", corpoJson("instancia", "b", "apelido", "A", "destino_padrao", "AGENTE"),
						"model_attributes_type", DICIONARIO, null, "body,destino_padrao"),
				caso("corpo e uma lista", "[]", "model_attributes_type", DICIONARIO, null, "body"),
				caso("sem corpo", null, "missing", "Field required", null, "body"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("corposDoPost")
	void ca02_4_post_invalido_da_422_no_formato_do_pydantic_e_nao_grava_nem_chama_a_evolution(String nome,
			String corpo, String tipo, String msg, String ctx, String loc) {
		int antes = contarNumeros();
		var r = post("/api/numeros", corpo);
		espera422Pydantic(r, tipo, msg, ctx == null ? null : ctx(ctx), (Object[]) loc.split(","));
		assertThat(contarNumeros()).isEqualTo(antes);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_4_o_item_do_422_nao_traz_input_ctx_nem_url_so_loc_msg_type() {
		var corpos = new String[] { corpoJson("instancia", "Teste", "apelido", "A"),
				corpoJson("instancia", "b", "apelido", 5), corpoJson("instancia", "b", "apelido", null),
				// (campo extra no POST não serve aqui: NumeroIn ignora extras e cadastra; só o PATCH tem extra=forbid)
				corpoJson("apelido", "A"), corpoJson("instancia", "b", "apelido", "   ") };
		for (String c : corpos) {
			var r = post("/api/numeros", c);
			assertThat(status(r)).as(c).isEqualTo(422);
			for (var item : corpo(r).path("detail")) {
				assertThat(item.propertyNames()).as(c).containsExactly("loc", "msg", "type");
			}
		}
	}

	@Test
	void ca02_4_dois_campos_invalidos_dao_dois_erros_na_ordem_dos_campos() {
		var r = post("/api/numeros", corpoJson("instancia", "B", "apelido", ""));
		assertThat(status(r)).isEqualTo(422);
		var lista = corpo(r).get("detail");
		assertThat(lista.size()).isEqualTo(2);
		assertThat(lista.get(0).get("type").asString()).isEqualTo("string_pattern_mismatch");
		assertThat(lista.get(0).get("loc").get(1).asString()).isEqualTo("instancia");
		assertThat(lista.get(1).get("type").asString()).isEqualTo("string_too_short");
		assertThat(lista.get(1).get("loc").get(1).asString()).isEqualTo("apelido");
	}

	/** Posição = e.pos do json.loads do Python (fastapi/routing.py:456, loc = ("body", e.pos)). */
	@ParameterizedTest(name = "{0} -> pos {1}")
	@CsvSource(delimiter = '|', value = { "{|1", "{\"a\":|5", "x|0", "nao e json|0", "{\"instancia\": \"a\",}|17" })
	void ca02_4_corpo_que_nao_e_json_da_422_json_invalid_com_a_posicao_do_python_e_nao_grava(String corpo, int pos) {
		var r = post("/api/numeros", corpo);
		espera422Pydantic(r, "json_invalid", "JSON decode error", null, "body", pos);
		assertThat(contarNumeros()).isEqualTo(1);
	}

	@ParameterizedTest
	@MethodSource("instanciasInvalidas")
	void ca02_4_instancia_fora_do_regex_da_422(Object instancia) {
		var r = post("/api/numeros", corpoJson("instancia", instancia, "apelido", "B"));
		assertThat(status(r)).as(String.valueOf(instancia)).isEqualTo(422);
		assertThat(contarNumeros()).isEqualTo(1);
		assertThat(evo.pedidos()).isEmpty();
		// port: test_post_numero_instancia_invalida_422
	}

	static Stream<Object> instanciasInvalidas() {
		return Stream.of("B", "Teste", "b!", "", " b", "b ", "a".repeat(41), "../x", "b/c", "b c", "é", "b\n",
				"b\u0000", "b.c", "😀", "b\t", "bá", "Bé", null, 123, List.of("b"), Map.of("a", "b"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "_", "-", "a-b_c9" })
	void ca02_4_instancia_no_limite_do_regex_e_aceita(String instancia) {
		assertThat(status(cadastrar(instancia, "ok"))).isEqualTo(201);
		// port: test_post_numero_instancia_no_limite_aceita
	}

	@Test
	void ca02_4_instancia_de_40_caracteres_aceita_e_de_41_nao() {
		assertThat(status(cadastrar("a".repeat(40), "ok"))).isEqualTo(201);
		assertThat(status(cadastrar("a".repeat(41), "ok"))).isEqualTo(422);
	}

	@Test
	void ca02_4_apelido_de_100_pontos_de_codigo_aceita_mesmo_com_200_unidades_utf16_e_101_nao() {
		String cem = "😀".repeat(100);
		var r = cadastrar("b", cem);
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(linha("b").get("apelido")).isEqualTo(cem);
		assertThat(status(cadastrar("c", "😀".repeat(101)))).isEqualTo(422);
		assertThat(status(cadastrar("d", "a".repeat(100)))).isEqualTo(201);
		assertThat(status(cadastrar("e", "a".repeat(101)))).isEqualTo(422);
	}

	@Test
	void ca02_4_o_strip_do_apelido_tira_os_espacos_unicode_como_o_python() {
		// O strip do pydantic (Rust trim) tira também o espaço inseparável (U+00A0) e o ideográfico (U+3000)
		var r = cadastrar("b", " Vendas　");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("apelido").asString()).isEqualTo("Vendas");
		assertThat(linha("b").get("apelido")).isEqualTo("Vendas");
		// com 100 letras mais espacos nas pontas passa: o limite vale depois do strip
		assertThat(status(cadastrar("c", " " + "a".repeat(100) + " "))).isEqualTo(201);
	}

	@ParameterizedTest
	@MethodSource("apelidosInvalidos")
	void ca02_4_apelido_vazio_depois_do_strip_ou_longo_ou_de_tipo_errado_da_422(Object apelido) {
		var r = post("/api/numeros", corpoJson("instancia", "b", "apelido", apelido));
		assertThat(status(r)).isEqualTo(422);
		assertThat(contarNumeros()).isEqualTo(1);
		// port: test_post_numero_apelido_invalido_422
	}

	static Stream<Object> apelidosInvalidos() {
		return Stream.of("", "   ", "\t\n", " ", null, "a".repeat(101), 5, true, List.of("x"));
	}

	// --- PATCH ---

	static Stream<Arguments> corposDoPatch() {
		return Stream.of(
				caso("campo extra principal", corpoJson("principal", true), "extra_forbidden",
						"Extra inputs are not permitted", null, "body,principal"),
				caso("campo extra instancia", corpoJson("instancia", "c"), "extra_forbidden",
						"Extra inputs are not permitted", null, "body,instancia"),
				caso("campo extra telefone", corpoJson("telefone", "5511"), "extra_forbidden",
						"Extra inputs are not permitted", null, "body,telefone"),
				caso("campo extra status", corpoJson("status", "conectado"), "extra_forbidden",
						"Extra inputs are not permitted", null, "body,status"),
				caso("apelido nulo", corpoJson("apelido", null), "string_type", STRING, null, "body,apelido"),
				caso("ativo nulo", corpoJson("ativo", null), "bool_type", "Input should be a valid boolean", null,
						"body,ativo"),
				caso("ativo sim", corpoJson("ativo", "sim"), "bool_parsing",
						"Input should be a valid boolean, unable to interpret input", null, "body,ativo"),
				caso("ativo 2", corpoJson("ativo", 2), "bool_parsing",
						"Input should be a valid boolean, unable to interpret input", null, "body,ativo"),
				caso("apelido vazio", corpoJson("apelido", "   "), "string_too_short", CURTO, "{\"min_length\":1}",
						"body,apelido"),
				caso("apelido longo", corpoJson("apelido", "x".repeat(101)), "string_too_long", LONGO,
						"{\"max_length\":100}", "body,apelido"),
				caso("bot_lid abc", corpoJson("bot_lid", "abc"), "string_pattern_mismatch", PADRAO_LID, CTX_LID,
						"body,bot_lid"),
				caso("bot_lid com 31 digitos", corpoJson("bot_lid", "1".repeat(31)), "string_pattern_mismatch",
						PADRAO_LID, CTX_LID, "body,bot_lid"),
				caso("bot_lid vazio", corpoJson("bot_lid", ""), "string_pattern_mismatch", PADRAO_LID, CTX_LID,
						"body,bot_lid"),
				caso("bot_lid com digitos arabes", corpoJson("bot_lid", "١٢٣"),
						"string_pattern_mismatch", PADRAO_LID, CTX_LID, "body,bot_lid"),
				caso("bot_lid com LID em maiuscula", corpoJson("bot_lid", "1@LID"), "string_pattern_mismatch",
						PADRAO_LID, CTX_LID, "body,bot_lid"),
				caso("bot_lid jid de telefone", corpoJson("bot_lid", "1@s.whatsapp.net"), "string_pattern_mismatch",
						PADRAO_LID, CTX_LID, "body,bot_lid"),
				caso("bot_lid numero", corpoJson("bot_lid", 123), "string_type", STRING, null, "body,bot_lid"),
				caso("destino com tipo nulo", corpoJson("destino_padrao", java.util.Collections.singletonMap("tipo", null)),
						"string_type", STRING, null, "body,destino_padrao,tipo"),
				caso("corpo e uma lista", "[]", "model_attributes_type", DICIONARIO, null, "body"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("corposDoPatch")
	void ca02_4_patch_invalido_da_422_no_formato_do_pydantic_e_nao_muda_nada(String nome, String corpo, String tipo,
			String msg, String ctx, String loc) {
		long id = semearNumero("b");
		var antes = todosOsNumeros();
		var r = patch(id, corpo);
		espera422Pydantic(r, tipo, msg, ctx == null ? null : ctx(ctx), (Object[]) loc.split(","));
		assertThat(todosOsNumeros()).isEqualTo(antes);
		// port: test_patch_numero_campos_imutaveis_ou_invalidos_422, test_patch_principal_imutavel
	}

	@Test
	void ca02_4_patch_com_dois_campos_extras_da_dois_erros() {
		long id = semearNumero("b");
		var r = patch(id, corpoJson("principal", true, "instancia", "x"));
		var lista = corpo(r).get("detail");
		assertThat(status(r)).isEqualTo(422);
		assertThat(lista.size()).isEqualTo(2);
		assertThat(lista.get(0).get("loc").get(1).asString()).isEqualTo("principal");
		assertThat(lista.get(1).get("loc").get(1).asString()).isEqualTo("instancia");
	}

	@Test
	void ca02_4_patch_do_principal_imutavel_nao_muda_o_principal() {
		var r = patch(idDoPrincipal, corpoJson("principal", false));
		assertThat(status(r)).isEqualTo(422);
		r = patch(idDoPrincipal, corpoJson("instancia", "nova"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(linha(idDoPrincipal)).containsEntry("instancia", "teste").containsEntry("principal", 1);
		// port: test_patch_principal_imutavel
	}

	// --- id do caminho ---

	static Stream<Arguments> idsInvalidos() {
		return Stream.of(
				caso("zero", "0", "greater_than_equal", MAIOR_QUE_UM, "{\"ge\":1}", "path,id"),
				caso("negativo", "-1", "greater_than_equal", MAIOR_QUE_UM, "{\"ge\":1}", "path,id"),
				caso("acima do maior INTEGER", "9223372036854775808", "less_than_equal", MENOR_QUE_MAX,
						"{\"le\":9223372036854775807}", "path,id"),
				caso("bem acima do maior INTEGER", "99999999999999999999999", "less_than_equal", MENOR_QUE_MAX,
						"{\"le\":9223372036854775807}", "path,id"),
				caso("texto", "abc", "int_parsing",
						"Input should be a valid integer, unable to parse string as an integer", null, "path,id"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("idsInvalidos")
	void ca02_4_id_do_caminho_fora_de_1_a_2_elevado_a_63_menos_1_da_422_nas_6_rotas_com_id(String nome, String id,
			String tipo, String msg, String ctx, String loc) {
		var rotas = List.of(new String[] { "PATCH", "{}" }, new String[] { "DELETE", null },
				new String[] { "POST", null, "/sincronizar-webhook" }, new String[] { "GET", null, "/status" },
				new String[] { "POST", null, "/desconectar" });
		for (var rota : rotas) {
			String sufixo = rota.length > 2 ? rota[2] : "";
			var r = enviar(rota[0], "/api/numeros/" + id + sufixo, tokenDoDono(), rota[1]);
			espera422Pydantic(r, tipo, msg, ctx == null ? null : ctx(ctx), (Object[]) loc.split(","));
		}
		assertThat(evo.pedidos()).isEmpty();
		assertThat(contarNumeros()).isEqualTo(1);
		// port: test_patch_e_sincronizar_numero_inexistente, test_rotas_id_invalido_422
	}

	@Test
	void ca02_4_id_do_caminho_e_corpo_invalidos_juntos_dao_os_dois_erros_caminho_primeiro() {
		var r = enviar("PATCH", "/api/numeros/0", tokenDoDono(), corpoJson("principal", true));
		var lista = corpo(r).get("detail");
		assertThat(status(r)).isEqualTo(422);
		assertThat(lista.size()).isEqualTo(2);
		assertThat(lista.get(0).get("loc").get(0).asString()).isEqualTo("path");
		assertThat(lista.get(1).get("loc").get(0).asString()).isEqualTo("body");
	}

	@Test
	void ca02_4_a_validacao_vem_antes_do_404_patch_de_numero_inexistente_com_corpo_invalido_da_422() {
		var r = patch(987654, corpoJson("principal", true));
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").isArray()).isTrue();
	}

	@Test
	void ca02_4_ativo_aceita_as_formas_do_pydantic_lax_true_false_yes_no_on_off_1_0() {
		long id = semearNumero("b");
		var esperado = new java.util.LinkedHashMap<Object, Boolean>();
		for (Object v : new Object[] { "true", "TRUE", "yes", "on", "1", 1 }) {
			esperado.put(v, true);
		}
		for (Object v : new Object[] { "false", "no", "off", "0", 0 }) {
			esperado.put(v, false);
		}
		esperado.forEach((valor, ativo) -> {
			var r = patch(id, corpoJson("ativo", valor));
			assertThat(status(r)).as(String.valueOf(valor)).isEqualTo(200);
			assertThat(corpo(r).get("ativo").asBoolean()).as(String.valueOf(valor)).isEqualTo(ativo);
			assertThat(linha(id).get("ativo")).isEqualTo(ativo ? 1 : 0);
		});
		for (Object invalido : new Object[] { "sim", " true", 2, "" }) {
			assertThat(status(patch(id, corpoJson("ativo", invalido)))).as(String.valueOf(invalido)).isEqualTo(422);
		}
	}

	@Test
	void ca02_4_a_lista_de_erros_nao_vaza_segredo() {
		var r = post("/api/numeros", corpoJson("instancia", "Teste", "apelido", "A"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).path("detail").isArray()).isTrue();
		assertThat(texto(r)).doesNotContain(SEGREDO_DO_WEBHOOK).doesNotContain(EvolutionFalsa.CHAVE);
	}
}
