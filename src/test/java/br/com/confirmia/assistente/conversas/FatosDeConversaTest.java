package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA06.12: fatos da conversa. {@code GET} em ordem de id e só os da conversa; {@code POST} com strip, mínimo 1, sem
 * máximo, {@code origem='manual'}, o jid da conversa e o {@code criado_em} do {@code Clock} (201 com a linha);
 * {@code DELETE} 204 ou 404 {@code Fato não encontrado nesta conversa} (fato de outra conversa continua lá). Portado de
 * test_api.py (fatos) e test_spec29 (CA29.4/6).
 */
class FatosDeConversaTest extends BaseDeConversas {

	private static final String NAO_ENCONTRADO = "Fato não encontrado nesta conversa";

	private long a;
	private long b;

	@BeforeEach
	void conversas() {
		a = novaConversa(JID_A);
		b = novaConversa(JID_B);
	}

	private MvcResult adicionar(long conversa, String json) {
		return json("POST", url(conversa, "/fatos"), tokenDoDono(), json);
	}

	@Test
	void ca06_12_get_lista_so_os_fatos_da_conversa_em_ordem_de_id() {
		long f2 = fato(a, "segundo", "manual");
		long f1 = fato(a, "primeiro", "auto");
		fato(b, "fato de B", "manual");
		var lista = ok(leitura(url(a, "/fatos")));
		assertThat(idsDe(lista)).containsExactly(f2, f1);
		assertThat(chaves(lista.get(0))).containsExactly("id", "conversa_id", "jid", "texto", "origem", "criado_em");
		assertThat(lista.get(0).get("conversa_id").asLong()).isEqualTo(a);
		assertThat(lista.get(0).get("jid").asString()).isEqualTo(JID_A);
		assertThat(lista.get(1).get("origem").asString()).isEqualTo("auto");
		assertThat(texto(leitura(url(a, "/fatos")))).doesNotContain("fato de B");
	}

	@Test
	void ca06_12_get_sem_fatos_devolve_lista_vazia() {
		var r = leitura(url(a, "/fatos"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("[]");
	}

	@Test
	void ca06_12_post_com_espacos_da_201_grava_o_texto_sem_eles_origem_manual_jid_e_criado_em_do_clock() {
		var r = adicionar(a, "{\"texto\": \"  x  \"}");
		var f = ok(r, 201);
		assertThat(chaves(f)).containsExactly("id", "conversa_id", "jid", "texto", "origem", "criado_em");
		assertThat(f.get("texto").asString()).isEqualTo("x");
		assertThat(f.get("origem").asString()).isEqualTo("manual");
		assertThat(f.get("jid").asString()).isEqualTo(JID_A);
		assertThat(f.get("conversa_id").asLong()).isEqualTo(a);
		assertThat(f.get("criado_em").asString()).isEqualTo(agoraLocal());
		assertThat(linhaDe("SELECT * FROM fato WHERE id = ?", f.get("id").asLong())).containsEntry("texto", "x")
				.containsEntry("origem", "manual").containsEntry("jid", JID_A).containsEntry("criado_em", agoraLocal());
	}

	@Test
	void ca06_12_o_texto_pode_ser_enorme_unicode_e_tem_o_controle_no_meio_preservado() {
		// o controle é o U+0001: o NUL o PostgreSQL não grava em texto (pendência da F1c)
		String enorme = "é🎉".repeat(50_000);
		var f = ok(adicionar(a, "{\"texto\": \"" + enorme + "\"}"), 201);
		assertThat(f.get("texto").asString()).isEqualTo(enorme);
		var c = ok(adicionar(a, "{\"texto\": \"  fato do abner 🎉 \\u0001  \"}"), 201);
		assertThat(c.get("texto").asString()).isEqualTo("fato do abner 🎉 \u0001");
		var rtl = ok(adicionar(a, "{\"texto\": \"שלום مرحبا\"}"), 201);
		assertThat(rtl.get("texto").asString()).isEqualTo("שלום مرحبا");
		// port: test_fatos_crud_e_isolamento
	}

	@Test
	void ca06_12_strip_e_o_do_pydantic_inclui_nbsp_e_espaco_ideografico_e_nao_os_separadores_de_arquivo() {
		assertThat(ok(adicionar(a, "{\"texto\": \"\\u00a0\\u3000x\\u2003\"}"), 201).get("texto").asString()).isEqualTo("x");
		assertThat(ok(adicionar(a, "{\"texto\": \"\\u001fx\\u001f\"}"), 201).get("texto").asString()).isEqualTo("\u001fx\u001f");
	}

	@ParameterizedTest(name = "texto [{0}]")
	@ValueSource(strings = {"", "   ", "\\n\\t", "\\u3000\\u00a0"})
	void ca06_12_texto_vazio_ou_so_espacos_da_422_string_too_short_e_nao_grava(String texto) {
		espera422(adicionar(a, "{\"texto\": \"" + texto + "\"}"), "string_too_short", "String should have at least 1 character",
				"body", "texto");
		assertThat(contar("SELECT count(*) FROM fato")).isZero();
		// port: test_fato_vazio_ou_so_espacos_422
	}

	@Test
	void ca06_12_texto_ausente_nulo_ou_de_tipo_errado_da_422() {
		espera422(adicionar(a, "{}"), "missing", "Field required", "body", "texto");
		espera422(adicionar(a, "{\"texto\": null}"), "string_type", "Input should be a valid string", "body", "texto");
		espera422(adicionar(a, "{\"texto\": 5}"), "string_type", "Input should be a valid string", "body", "texto");
		espera422(adicionar(a, "{\"texto\": [\"x\"]}"), "string_type", "Input should be a valid string", "body", "texto");
		assertThat(contar("SELECT count(*) FROM fato")).isZero();
	}

	@Test
	void ca06_12_surrogate_solto_em_campo_com_restricao_da_422_string_unicode() {
		espera422(adicionar(a, "{\"texto\": \"\\ud800\"}"), "string_unicode",
				"Input should be a valid string, unable to parse raw data as a unicode string", "body", "texto");
		assertThat(contar("SELECT count(*) FROM fato")).isZero();
	}

	@Test
	void ca06_12_par_de_surrogates_escapado_vale_como_emoji() {
		assertThat(ok(adicionar(a, "{\"texto\": \"\\ud83c\\udf89\"}"), 201).get("texto").asString()).isEqualTo("🎉");
	}

	@Test
	void ca06_12_delete_da_204_e_apaga_so_aquele_fato() {
		long f1 = fato(a, "um", "manual");
		long f2 = fato(a, "dois", "manual");
		var r = apagar(url(a, "/fatos/" + f1), tokenDoDono());
		assertThat(status(r)).isEqualTo(204);
		assertThat(texto(r)).isEmpty();
		assertThat(idsDe(ok(leitura(url(a, "/fatos"))))).containsExactly(f2);
	}

	@Test
	void ca06_12_fato_de_outra_conversa_da_404_e_o_fato_continua_la() {
		long deB = fato(b, "fato de B", "manual");
		espera(apagar(url(a, "/fatos/" + deB), tokenDoDono()), 404, NAO_ENCONTRADO);
		assertThat(contar("SELECT count(*) FROM fato WHERE id = " + deB)).isEqualTo(1);
		// port: test_fatos_crud_e_isolamento, test_ca29_6_isolamento_por_conversa
	}

	@Test
	void ca06_12_fato_inexistente_da_404_e_fato_id_invalido_da_422() {
		espera(apagar(url(a, "/fatos/987654"), tokenDoDono()), 404, NAO_ENCONTRADO);
		espera(apagar(url(a, "/fatos/" + MAIOR_ID), tokenDoDono()), 404, NAO_ENCONTRADO);
		espera422(apagar(url(a, "/fatos/0"), tokenDoDono()), "greater_than_equal", MAIOR_QUE_UM, "path", "fato_id");
		espera422(apagar(url(a, "/fatos/9223372036854775808"), tokenDoDono()), "less_than_equal", MENOR_QUE_MAX, "path",
				"fato_id");
		espera422(apagar(url(a, "/fatos/abc"), tokenDoDono()), "int_parsing", INT_PARSING, "path", "fato_id");
		// port: test_fato_id_enorme_nao_da_500
	}

	@Test
	void ca06_12_caminho_com_os_dois_ids_ruins_junta_os_erros_na_ordem_do_caminho() {
		var r = apagar("/api/conversas/0/fatos/0", tokenDoDono());
		assertThat(erros(r)).containsExactly(erro("greater_than_equal", MAIOR_QUE_UM, "path", "id"),
				erro("greater_than_equal", MAIOR_QUE_UM, "path", "fato_id"));
	}

	@Test
	void ca06_12_conversa_inexistente_da_404_conversa_em_get_post_e_delete() {
		espera(leitura(url(987654, "/fatos")), 404, NAO_ENCONTRADA);
		espera(adicionar(987654, "{\"texto\": \"x\"}"), 404, NAO_ENCONTRADA);
		espera(apagar(url(987654, "/fatos/1"), tokenDoDono()), 404, NAO_ENCONTRADA);
		assertThat(contar("SELECT count(*) FROM fato")).isZero();
		// port: test_conversa_inexistente_404_em_tudo
	}

	@Test
	void ca06_12_o_422_do_corpo_vem_antes_do_404_da_conversa() {
		espera422(adicionar(987654, "{\"texto\": \"\"}"), "string_too_short", "String should have at least 1 character", "body",
				"texto");
	}

	@Test
	void ca06_12_sem_token_da_401_e_nada_e_gravado() {
		espera(json("POST", url(a, "/fatos"), null, "{\"texto\": \"x\"}"), 401, AUSENTE);
		espera(obter(url(a, "/fatos"), null), 401, AUSENTE);
		assertThat(contar("SELECT count(*) FROM fato")).isZero();
	}

	@Test
	void ca06_12_post_e_delete_auditam_com_status_e_alvos_e_o_get_nao() {
		var f = ok(adicionar(a, "{\"texto\": \"x\"}"), 201);
		leitura(url(a, "/fatos"));
		long fato = f.get("id").asLong();
		apagar(url(a, "/fatos/" + fato), tokenDoDono());
		apagar(url(a, "/fatos/" + fato), tokenDoDono());
		var l = auditoriaTodas();
		assertThat(l).extracting(m -> m.get("metodo") + " " + m.get("rota") + " " + m.get("status")).containsExactly(
				"POST /api/conversas/{id}/fatos 201", "DELETE /api/conversas/{id}/fatos/{fato_id} 204",
				"DELETE /api/conversas/{id}/fatos/{fato_id} 404");
		assertThat(l.get(0).get("alvo")).isEqualTo("{\"id\": " + a + "}");
		assertThat(l.get(1).get("alvo")).isEqualTo("{\"id\": " + a + ", \"fato_id\": " + fato + "}");
	}
}
