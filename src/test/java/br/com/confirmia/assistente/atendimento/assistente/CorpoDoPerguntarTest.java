package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * CA17.3: o corpo do POST (ra.py:28-35). Cada caso inválido dá 422 sem pedido à falsa e sem linha no histórico; 422 só com
 * loc e msg (ADR-004). Portes de test_pergunta_vazia_ou_so_espaco_da_422, test_corpo_malformado_da_422_sem_chamar_a_api,
 * test_corpo_que_nao_e_json_da_422, test_pergunta_de_4000_passa_e_de_4001_nao, test_ca42_10_fio_id_fora_do_formato_da_422 e os
 * ataques de caractere nulo e surrogate solto.
 */
class CorpoDoPerguntarTest extends BaseDaAssistente {

	private void ruim(String corpo, String tipo) {
		var r = perguntarComCorpo(corpo);
		assertThat(r.status()).as(corpo).isEqualTo(422);
		assertThat(r.json().path("detail").get(0).propertyNames()).containsExactlyInAnyOrder("loc", "msg");
		if (tipo != null) {
			assertThat(r.tipos422()).as(corpo).contains(tipo);
		}
		assertThat(chamadas()).isEmpty();
		assertThat(linhas()).isEmpty();
	}

	// port: test_spec42_assistente.py::test_pergunta_vazia_ou_so_espaco_da_422
	@Test
	void ca17_3_pergunta_vazia_ou_so_espaco_do_python_da_422_depois_do_strip() {
		for (String p : List.of("", " ", "\\n\\t  \\n", "\u00a0", "\\u00a0", "\\u2003", "\\u3000")) {
			ruim("{\"pergunta\":\"" + p + "\"}", "string_too_short");
		}
	}

	// port: test_spec42_assistente.py::test_pergunta_de_4000_passa_e_de_4001_nao
	@Test
	void ca17_3_pergunta_de_4000_passa_e_de_4001_nao_em_pontos_de_codigo_depois_do_strip() {
		ok(perguntar("a".repeat(4000)));
		assertThat(perguntar("a".repeat(4001)).status()).isEqualTo(422);
		assertThat(perguntar(" ".repeat(50) + "a".repeat(4000) + " ".repeat(50)).status()).isEqualTo(200);
		assertThat(perguntar("ç".repeat(4000)).status()).isEqualTo(200);
		var longa = perguntar(pontoDeCodigo(0x1F600).repeat(4001));
		assertThat(longa.status()).isEqualTo(422);
		assertThat(longa.tipos422()).contains("string_too_long");
		assertThat(chamadas()).hasSize(3);
	}

	// port: test_spec42_assistente.py::test_corpo_malformado_da_422_sem_chamar_a_api
	@Test
	void ca17_3_corpo_malformado_ou_com_tipo_errado_da_422() {
		for (String corpo : List.of("{}", "{\"pergunta\":null}", "{\"pergunta\":5}", "{\"pergunta\":[\"a\"]}", "{\"pergunta\":{\"a\":1}}", "[]",
				"\"texto\"", "null")) {
			ruim(corpo, null);
		}
		ruim("{\"pergunta\":\"oi\",\"extra\":1}", "extra_forbidden");
		ruim("{\"pergunta\":\"oi\",\"fio_id\":null,\"usuario_id\":1}", "extra_forbidden");
	}

	// port: test_spec42_assistente.py::test_corpo_que_nao_e_json_da_422
	@Test
	void ca17_3_corpo_que_nao_e_json_ou_ausente_da_422() {
		ruim("{nao json", null);
		var r = http("POST", API + R_PERGUNTAR, tokenDoDono, (byte[]) null);
		assertThat(r.status()).isEqualTo(422);
		assertThat(chamadas()).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_10_fio_id_fora_do_formato_da_422
	@Test
	void ca17_3_fio_id_vazio_longo_ou_de_tipo_errado_da_422() {
		ruim("{\"pergunta\":\"oi\",\"fio_id\":\"\"}", "string_too_short");
		ruim("{\"pergunta\":\"oi\",\"fio_id\":\"" + "a".repeat(65) + "\"}", "string_too_long");
		ruim("{\"pergunta\":\"oi\",\"fio_id\":123}", null);
		ruim("{\"pergunta\":\"oi\",\"fio_id\":[]}", null);
		ruim("{\"pergunta\":\"oi\",\"fio_id\":{}}", null);
	}

	// port: test_spec42_assistente.py::test_pergunta_com_caractere_nulo_e_controle_nao_derruba
	@Test
	void ca17_3_pergunta_com_nulo_e_controle_passa() {
		// o NUL virou U+0001: o PostgreSQL não grava NUL em texto (pendência da F1c); o controle de escape (ESC) segue
		assertThat(perguntar("oi\u0001tchau\u001b[31m").status()).isEqualTo(200);
		assertThat(linhas().get(0).get("texto")).isEqualTo("oi\u0001tchau\u001b[31m");
	}

	// port: test_spec42_assistente.py::test_pergunta_com_surrogate_solto_nao_vira_500
	@Test
	void ca17_3_surrogate_solto_escapado_na_pergunta_da_422_string_unicode() {
		var r = http("POST", API + R_PERGUNTAR, tokenDoDono, "{\"pergunta\": \"oi \\ud83d fim\"}".getBytes(StandardCharsets.UTF_8));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).contains("string_unicode");
		assertThat(chamadas()).isEmpty();
		assertThat(linhas()).isEmpty();
	}

	@Test
	void ca17_3_corpo_acima_de_1_mib_da_413_e_utf8_invalido_da_400_sem_pedido() {
		var enorme = "{\"pergunta\":\"" + "a".repeat(1_048_576) + "\"}";
		assertThat(perguntarComCorpo(enorme).status()).isEqualTo(413);
		var ruim = http("POST", API + R_PERGUNTAR, tokenDoDono, new byte[]{'{', '"', 'p', (byte) 0xff, (byte) 0xfe, '"', '}'});
		assertThat(ruim.status()).isEqualTo(400);
		assertThat(chamadas()).isEmpty();
		assertThat(linhas()).isEmpty();
	}
}
