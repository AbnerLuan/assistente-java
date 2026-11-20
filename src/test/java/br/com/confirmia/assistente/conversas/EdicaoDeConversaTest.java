package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA06.5: {@code PUT /api/conversas/{id}} grava só os campos enviados ({@code model_fields_set}), devolve o detalhe, e o
 * {@code limite_diario_usd} segue o leitor de real estrito (D6): aceita 0, 0.0, 0.5, 2, 1e-9 e 1e300; recusa texto, bool,
 * lista, objeto, negativo, NaN e infinito com o {@code type} do pydantic e deixa o gravado. Um limite novo e diferente
 * zera {@code limite_avisado_em} ({@code 2} e {@code 2.0} são iguais). Portado de test_qa_custos.py (PUT do limite),
 * test_api.py (put_conversa_*) e test_spec29 (CA29.4).
 */
class EdicaoDeConversaTest extends BaseDeConversas {

	private long id;

	@BeforeEach
	void conversaDoTeste() {
		id = novaConversa(JID_A);
		sql("UPDATE conversa SET apelido = 'Abner' WHERE id = ?", id);
	}

	private MvcResult editar(String json) {
		return json("PUT", url(id), tokenDoDono(), json);
	}

	private void limiteGravado(Double esperado) {
		assertThat(conversaNoBanco(id).get("limite_diario_usd")).isEqualTo(esperado);
	}

	@Test
	void ca06_5_corpo_vazio_nao_muda_nada_e_devolve_o_detalhe() {
		var antes = conversaNoBanco(id);
		var c = ok(editar("{}"));
		assertThat(chaves(c)).containsExactlyElementsOf(CHAVES_DO_DETALHE);
		assertThat(conversaNoBanco(id)).isEqualTo(antes);
		assertThat(c.get("autorizada").asBoolean()).isTrue();
	}

	@Test
	void ca06_5_so_os_campos_enviados_mudam_apelido_autorizada_responder_sempre() {
		sql("UPDATE conversa SET limite_diario_usd = 3, responder_sempre = 1 WHERE id = ?", id);
		var c = ok(editar("{\"autorizada\": false}"));
		assertThat(c.get("autorizada").asBoolean()).isFalse();
		assertThat(conversaNoBanco(id)).containsEntry("autorizada", 0L).containsEntry("responder_sempre", 1L)
			.containsEntry("apelido", "Abner").containsEntry("limite_diario_usd", 3.0);
		c = ok(editar("{\"responder_sempre\": false, \"apelido\": \"Novo Nome\"}"));
		assertThat(conversaNoBanco(id)).containsEntry("autorizada", 0L).containsEntry("responder_sempre", 0L)
			.containsEntry("apelido", "Novo Nome");
		// port: test_put_conversa_desautoriza_e_webhook_para (a parte da rota)
	}

	@Test
	void ca06_5_put_so_com_autorizada_preserva_o_apelido() {
		var c = ok(editar("{\"autorizada\": true}"));
		assertThat(c.get("apelido").asString()).isEqualTo("Abner");
		// port: test_put_conversa_sem_apelido_preserva_apelido
	}

	@Test
	void ca06_5_apelido_null_limpa_e_so_lixo_ou_vazio_tambem_viram_null() {
		var c = ok(editar("{\"apelido\": null}"));
		assertThat(c.get("apelido").isNull()).isTrue();
		sql("UPDATE conversa SET apelido = 'Abner' WHERE id = ?", id);
		assertThat(ok(editar("{\"apelido\": \"\"}")).get("apelido").isNull()).isTrue();
		sql("UPDATE conversa SET apelido = 'Abner' WHERE id = ?", id);
		assertThat(ok(editar("{\"apelido\": \"[]():\"}")).get("apelido").isNull()).isTrue();
	}

	@Test
	void ca06_5_apelido_passa_por_limpar_nome() {
		assertThat(ok(editar("{\"apelido\": \"  [Ana]: Maria\\n \"}")).get("apelido").asString()).isEqualTo("Ana Maria");
		assertThat(ok(editar("{\"apelido\": \"" + "x".repeat(90) + "\"}")).get("apelido").asString())
			.isEqualTo("x".repeat(60));
	}

	@Test
	void ca06_5_campos_desconhecidos_sao_ignorados() {
		var antes = conversaNoBanco(id);
		ok(editar("{\"jid\": \"5599@s.whatsapp.net\", \"destino_tipo\": \"SERVICO\", \"numero_id\": 99, \"outro\": 1}"));
		assertThat(conversaNoBanco(id)).isEqualTo(antes);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = { "autorizada", "responder_sempre" })
	void ca06_5_null_em_booleano_da_422_bool_type_e_nao_grava(String campo) {
		var antes = conversaNoBanco(id);
		espera422(editar("{\"" + campo + "\": null}"), "bool_type", "Input should be a valid boolean", "body", campo);
		assertThat(conversaNoBanco(id)).isEqualTo(antes);
	}

	@Test
	void ca06_5_booleano_com_texto_estranho_da_bool_parsing_e_lax_aceita_yes_e_1() {
		espera422(editar("{\"autorizada\": \"talvez\"}"), "bool_parsing",
				"Input should be a valid boolean, unable to interpret input", "body", "autorizada");
		assertThat(erros(editar("{\"autorizada\": \"talvez\", \"responder_sempre\": []}"))).containsExactly(
				erro("bool_parsing", "Input should be a valid boolean, unable to interpret input", "body", "autorizada"),
				erro("bool_type", "Input should be a valid boolean", "body", "responder_sempre"));
		ok(editar("{\"autorizada\": \"no\", \"responder_sempre\": 1}"));
		assertThat(conversaNoBanco(id)).containsEntry("autorizada", 0L).containsEntry("responder_sempre", 1L);
	}

	@Test
	void ca06_5_autorizar_conversa_sem_destino_da_409_com_o_id_literal_e_nada_muda() {
		long pend = pendente(n1, JID_B, "Zé");
		var antes = conversaNoBanco(pend);
		var r = json("PUT", url(pend), tokenDoDono(), "{\"autorizada\": true, \"apelido\": \"Outro\"}");
		espera(r, 409, MSG_SEM_DESTINO);
		assertThat(conversaNoBanco(pend)).isEqualTo(antes);
		// port: test_autorizar_pendente_sem_destino_409
	}

	@Test
	void ca06_5_desautorizar_ou_editar_outros_campos_em_conversa_sem_destino_pode() {
		long pend = pendente(n1, JID_B, "Zé");
		var c = ok(json("PUT", url(pend), tokenDoDono(), "{\"autorizada\": false, \"apelido\": \"Ana\"}"));
		assertThat(c.get("apelido").asString()).isEqualTo("Ana");
	}

	// --- limite_diario_usd (D6) ---

	@ParameterizedTest(name = "limite {0}")
	@ValueSource(strings = { "0", "0.0", "0.5", "2", "1e-9", "1e300", "2.5", "123456789012345678901234567890" })
	void ca06_5_limite_aceita_os_valores_validos_e_grava_o_real(String bruto) {
		var c = ok(editar("{\"limite_diario_usd\": " + bruto + "}"));
		double esperado = Double.parseDouble(bruto);
		assertThat(c.get("limite_diario_usd").asDouble()).isEqualTo(esperado);
		assertThat(conversaNoBanco(id).get("limite_diario_usd")).isEqualTo(esperado);
		// port: test_put_limite_aceita
	}

	@Test
	void ca06_5_limite_menos_zero_passa_como_no_python() {
		var c = ok(editar("{\"limite_diario_usd\": -0.0}"));
		assertThat(c.get("limite_diario_usd").asDouble() == 0.0).isTrue();
	}

	static Stream<Arguments> limitesNoTextoDoPython() {
		return Stream.of(Arguments.of("0", "0.0"), Arguments.of("0.0", "0.0"), Arguments.of("2", "2.0"),
				Arguments.of("0.5", "0.5"), Arguments.of("1e-9", "1e-09"), Arguments.of("1e300", "1e+300"),
				Arguments.of("0.00001", "1e-05"), Arguments.of("0.0005", "0.0005"), Arguments.of("2.5", "2.5"),
				Arguments.of("100", "100.0"));
	}

	@ParameterizedTest(name = "{0} sai {1}")
	@MethodSource("limitesNoTextoDoPython")
	void ca06_5_o_limite_sai_no_texto_do_repr_de_float_do_python(String enviado, String texto) {
		var r = editar("{\"limite_diario_usd\": " + enviado + "}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(compacto(r)).contains("\"limite_diario_usd\":" + texto + ",");
		var lista = leitura("/api/conversas");
		assertThat(compacto(lista)).contains("\"limite_diario_usd\":" + texto + ",");
	}

	@Test
	void ca06_5_limite_null_volta_a_ilimitado_e_sem_o_campo_o_limite_nao_muda() {
		sql("UPDATE conversa SET limite_diario_usd = 3 WHERE id = ?", id);
		var c = ok(editar("{\"apelido\": \"X\"}"));
		assertThat(c.get("limite_diario_usd").asDouble()).isEqualTo(3.0);
		c = ok(editar("{\"limite_diario_usd\": null}"));
		assertThat(c.get("limite_diario_usd").isNull()).isTrue();
		limiteGravado(null);
		// port: test_put_limite_null_volta_a_ilimitado, test_put_sem_o_campo_nao_mexe_no_limite
	}

	static Stream<Arguments> limitesRecusados() {
		return Stream.of(Arguments.of("-1", "greater_than_equal", "Input should be greater than or equal to 0"),
				Arguments.of("-0.0001", "greater_than_equal", "Input should be greater than or equal to 0"),
				Arguments.of("\"1.5\"", "float_type", "Input should be a valid number"),
				Arguments.of("\"abc\"", "float_type", "Input should be a valid number"),
				Arguments.of("true", "float_type", "Input should be a valid number"),
				Arguments.of("false", "float_type", "Input should be a valid number"),
				Arguments.of("[]", "float_type", "Input should be a valid number"),
				Arguments.of("{}", "float_type", "Input should be a valid number"),
				Arguments.of("[1]", "float_type", "Input should be a valid number"),
				Arguments.of("NaN", "finite_number", "Input should be a finite number"),
				Arguments.of("Infinity", "finite_number", "Input should be a finite number"),
				Arguments.of("-Infinity", "finite_number", "Input should be a finite number"),
				Arguments.of("1e400", "finite_number", "Input should be a finite number"),
				Arguments.of("-1e400", "finite_number", "Input should be a finite number"));
	}

	@ParameterizedTest(name = "limite {0}")
	@MethodSource("limitesRecusados")
	void ca06_5_limite_recusado_da_422_com_o_type_do_pydantic_e_o_gravado_fica(String bruto, String type, String msg) {
		sql("UPDATE conversa SET limite_diario_usd = 3, limite_avisado_em = '2026-10-01' WHERE id = ?", id);
		var r = editar("{\"limite_diario_usd\": " + bruto + "}");
		espera422(r, type, msg, "body", "limite_diario_usd");
		limiteGravado(3.0);
		assertThat(conversaNoBanco(id)).containsEntry("limite_avisado_em", "2026-10-01");
		// port: test_put_limite_recusa, test_put_limite_recusa_nan_e_infinito
	}

	@Test
	void ca06_5_trocar_o_limite_por_outro_valor_zera_limite_avisado_em() {
		sql("UPDATE conversa SET limite_diario_usd = 2, limite_avisado_em = '2026-10-01' WHERE id = ?", id);
		ok(editar("{\"limite_diario_usd\": 3}"));
		assertThat(conversaNoBanco(id).get("limite_avisado_em")).isNull();
		sql("UPDATE conversa SET limite_avisado_em = '2026-10-02' WHERE id = ?", id);
		ok(editar("{\"limite_diario_usd\": null}"));
		assertThat(conversaNoBanco(id).get("limite_avisado_em")).isNull();
	}

	@Test
	void ca06_5_mandar_o_mesmo_valor_nao_zera_e_dois_e_dois_ponto_zero_sao_iguais() {
		sql("UPDATE conversa SET limite_diario_usd = 2.0, limite_avisado_em = '2026-10-01' WHERE id = ?", id);
		ok(editar("{\"limite_diario_usd\": 2}"));
		assertThat(conversaNoBanco(id)).containsEntry("limite_avisado_em", "2026-10-01");
		ok(editar("{\"limite_diario_usd\": 2.0}"));
		assertThat(conversaNoBanco(id)).containsEntry("limite_avisado_em", "2026-10-01");
	}

	@Test
	void ca06_5_ilimitado_para_ilimitado_nao_zera_mas_de_ilimitado_para_zero_zera() {
		sql("UPDATE conversa SET limite_avisado_em = '2026-10-01' WHERE id = ?", id);
		ok(editar("{\"limite_diario_usd\": null}"));
		assertThat(conversaNoBanco(id)).containsEntry("limite_avisado_em", "2026-10-01");
		ok(editar("{\"limite_diario_usd\": 0}"));
		assertThat(conversaNoBanco(id).get("limite_avisado_em")).isNull();
	}

	@Test
	void ca06_5_editar_outro_campo_nao_zera_limite_avisado_em() {
		sql("UPDATE conversa SET limite_diario_usd = 2, limite_avisado_em = '2026-10-01' WHERE id = ?", id);
		ok(editar("{\"apelido\": \"Y\", \"autorizada\": true}"));
		assertThat(conversaNoBanco(id)).containsEntry("limite_avisado_em", "2026-10-01");
	}

	// --- corpo malformado, 404, ordem, ids ---

	@ParameterizedTest(name = "corpo [{0}]")
	@ValueSource(strings = { "nao é json", "[1]", "null", "1", "\"x\"", "true" })
	void ca06_5_corpos_que_nao_sao_objeto_dao_422_e_nada_muda(String corpo) {
		var antes = conversaNoBanco(id);
		var r = editar(corpo);
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(conversaNoBanco(id)).isEqualTo(antes);
		// port: test_put_limite_corpo_malformado
	}

	@Test
	void ca06_5_tipos_de_corpo_no_formato_do_pydantic() {
		espera422(editar("nao é json"), "json_invalid", "JSON decode error", "body", 0);
		espera422(editar("[1]"), "model_attributes_type", "Input should be a valid dictionary or object to extract fields from",
				"body");
		espera422(editar("null"), "missing", "Field required", "body");
		espera422(editar("1"), "model_attributes_type", "Input should be a valid dictionary or object to extract fields from",
				"body");
	}

	@Test
	void ca06_5_conversa_inexistente_da_404_e_a_validacao_do_corpo_vem_antes_do_404() {
		espera(json("PUT", url(987654), tokenDoDono(), "{\"limite_diario_usd\": 1}"), 404, NAO_ENCONTRADA);
		espera(json("PUT", url(987654), tokenDoDono(), "{}"), 404, NAO_ENCONTRADA);
		espera422(json("PUT", url(987654), tokenDoDono(), "{\"autorizada\": null}"), "bool_type",
				"Input should be a valid boolean", "body", "autorizada");
		// port: test_put_limite_jid_inexistente_404
	}

	@Test
	void ca06_5_o_404_vem_antes_do_409_de_autorizar_sem_destino() {
		espera(json("PUT", url(987654), tokenDoDono(), "{\"autorizada\": true}"), 404, NAO_ENCONTRADA);
	}

	@Test
	void ca06_5_caminho_e_corpo_ruins_juntam_os_erros_na_mesma_lista_caminho_primeiro() {
		var r = json("PUT", "/api/conversas/0", tokenDoDono(), "{\"autorizada\": null}");
		assertThat(erros(r)).containsExactly(erro("greater_than_equal", MAIOR_QUE_UM, "path", "id"),
				erro("bool_type", "Input should be a valid boolean", "body", "autorizada"));
		espera422(json("PUT", "/api/conversas/9223372036854775808", tokenDoDono(), "{}"), "less_than_equal", MENOR_QUE_MAX,
				"path", "id");
	}

	@Test
	void ca06_5_sem_token_da_401_e_o_limite_continua_o_mesmo() {
		espera(json("PUT", url(id), null, "{\"limite_diario_usd\": 1}"), 401, AUSENTE);
		limiteGravado(null);
		// port: test_put_limite_sem_token_401
	}

	@Test
	void ca06_5_cada_edicao_audita_com_o_status_real_e_o_alvo_id() {
		editar("{\"apelido\": \"A\"}");
		editar("{\"autorizada\": null}");
		json("PUT", url(987654), tokenDoDono(), "{}");
		var l = auditoriaTodas();
		assertThat(l).extracting(m -> m.get("status")).containsExactly(200L, 422L, 404L);
		assertThat(l.getFirst()).containsEntry("rota", "/api/conversas/{id}").containsEntry("metodo", "PUT")
			.containsEntry("alvo", "{\"id\": " + id + "}");
	}

	@Test
	void ca06_5_apelido_unicode_com_emoji_e_surrogate_escapado_valido() {
		var c = ok(editar("{\"apelido\": \"Zé \\ud83c\\udf89 שלום\"}"));
		assertThat(c.get("apelido").asString()).isEqualTo("Zé 🎉 שלום");
	}
}
