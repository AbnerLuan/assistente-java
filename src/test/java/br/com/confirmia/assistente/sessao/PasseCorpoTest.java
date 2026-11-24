package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/** CA09.8: corpo do trocar lido à mão (D7), JSON lido pelo Jackson (FI-1, regra 5) e Content-Length cru (D9), no MockMvc. */
class PasseCorpoTest extends PasseBase {

	private static byte[] bytes(String texto) {
		return texto.getBytes(StandardCharsets.UTF_8);
	}

	private void esperaCorpoGrande(MvcResult r) {
		espera422(r, "too_long", "corpo grande demais", "body");
		assertThat(r.getResponse().getContentAsByteArray().length).isLessThan(2000);
		assertThat(texto(r)).doesNotContain("aaaaaaaaaaaaaaaaaaaaaaaa");
	}

	@ParameterizedTest
	@ValueSource(ints = {4097, 64 * 1024, 10 * 1024 * 1024})
	void ca09_8_corpo_enorme_422_too_long(int tamanho) {
		// port: test_spec09_passe.py::test_ca09_5_corpo_enorme_422
		byte[] corpo = bytes("{\"passe\": \"" + "a".repeat(tamanho) + "\"}");
		esperaCorpoGrande(trocarCru(corpo, "application/json", String.valueOf(corpo.length), null));
		// sem Content-Length (chunked): o limite vale na leitura
		esperaCorpoGrande(trocarCru(corpo, "application/json", null, ip(2)));
	}

	@Test
	void ca09_8_corpo_de_10mb_sem_content_length_422() {
		// port: test_spec09_passe.py::test_ca09_5_corpo_de_10mb_sem_content_length_422
		byte[] corpo = new byte[10 * 1024 * 1024];
		java.util.Arrays.fill(corpo, (byte) 'a');
		esperaCorpoGrande(trocarCru(corpo, "application/json", null, null));
	}

	@Test
	void ca09_8_corpo_em_12_pedacos_acima_do_limite_422() {
		// port: test_qa_spec09_passe.py::test_ca09_5_corpo_em_pedacos_acima_do_limite_422 (o "sobram bytes" é da classe do servidor real)
		var corpo = new java.io.ByteArrayOutputStream();
		corpo.writeBytes(bytes("{\"passe\": \""));
		for (int i = 0; i < 10; i++) {
			corpo.writeBytes(bytes("a".repeat(1000)));
		}
		corpo.writeBytes(bytes("\"}"));
		esperaCorpoGrande(trocarCru(corpo.toByteArray()));
	}

	@Test
	void ca09_8_content_length_acima_do_limite_e_recusado_sem_ler_e_igual_ao_limite_passa() {
		String p = passe();
		byte[] corpo = bytes(paraJson(mapa("passe", p)));
		esperaCorpoGrande(trocarCru(corpo, "application/json", "4097", null));
		assertThat(jtiUsados()).isEmpty();
		aceito(trocarCru(corpo, "application/json", "4096", ip(2)));
		// 10 dígitos com zeros à esquerda ainda casam [0-9]{1,10}
		aceito(trocarCru(bytes(paraJson(mapa("passe", passe()))), "application/json", "0000000010", ip(3)));
	}

	@ParameterizedTest
	@ValueSource(strings = {"²", "¹²³", "-1", "1e3", " 10", "0x10", "", "10 ", "1_0", "+10", "١٢٣", "００１０", "99999999999"})
	void ca09_8_content_length_estranho_da_422_com_o_texto_exato_nunca_500(String valor) {
		// port: test_qa_spec09_passe.py::test_ca09_5_content_length_estranho_nunca_500
		var r = trocarCru(bytes("{\"passe\": \"lixo\"}"), "application/json", valor, null);
		assertThat(status(r)).isIn(401, 413, 422);
		espera422(r, "value_error", "Content-Length inválido", "header", "content-length");
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_8_content_length_de_5000_digitos_nunca_500() {
		var r = trocarCru(bytes("{\"passe\": \"lixo\"}"), "application/json", "9".repeat(5000), null);
		assertThat(status(r)).isIn(401, 413, 422);
		espera422(r, "value_error", "Content-Length inválido", "header", "content-length");
	}

	static Stream<Arguments> malformados() {
		return Stream.of("", "nao e json", "{", "[]", "[\"x\"]", "null", "123", "\"passe\"", "{}", "{\"passe\": null}",
				"{\"passe\": 123}", "{\"passe\": true}", "{\"passe\": [\"a.b.c\"]}", "{\"passe\": {\"x\": 1}}",
				"{\"passe\": \"\"}", "{\"senha\": \"senha-admin-teste\"}", "{\"passe\": \"\\ud800\"}",
				"{\"passe\": \"\u0000\"}", "{\"passe\": \"\\u0000\"}").map(Arguments::of);
	}

	@ParameterizedTest
	@MethodSource("malformados")
	void ca09_8_corpo_malformado_401_ou_422_nunca_500(String corpo) {
		// port: test_spec09_passe.py::test_ca09_5_corpo_malformado_401_ou_422_nunca_500 (19 de 20 aqui; o 20º tem bytes crus abaixo)
		var r = trocarCru(bytes(corpo));
		assertThat(status(r)).isIn(401, 422);
		if (status(r) == 401) {
			recusado(r);
		}
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_8_corpo_malformado_com_bytes_invalidos_401_ou_422() {
		var r = trocarCru(new byte[]{(byte) 0xFF, (byte) 0xFE, 0x00, '{'});
		assertThat(status(r)).isEqualTo(422);
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_8_passe_valido_em_corpo_de_tipo_errado_ou_json_quebrado_nunca_volta_e_continua_valido() {
		// port: test_spec09_passe.py::test_ca09_5_corpo_malformado_nao_ecoa_o_passe
		String p = passe();
		String assinatura = p.split("\\.")[2];
		int n = 0;
		for (String corpo : List.of(paraJson(mapa("passe", List.of(p))), paraJson(mapa("passe", mapa("p", p))),
				"{\"passe\": \"" + p + "\"", paraJson(mapa("passe", p, "x", 1)).replaceFirst("}$", ""),
				paraJson(List.of(mapa("passe", p))))) {
			var r = trocarCru(bytes(corpo), "application/json", null, ip(++n));
			assertThat(status(r)).isIn(401, 422);
			assertThat(texto(r)).doesNotContain(p).doesNotContain(assinatura);
		}
		aceito(trocar(p, ip(50)));
	}

	@Test
	void ca09_8_passe_com_3000_a_no_fim_da_401_e_o_original_continua_valido() {
		// port: test_spec09_passe.py::test_ca09_5_passe_valido_dentro_do_limite_mas_jwt_com_lixo_no_fim_401
		String p = passe();
		recusado(trocar(p + "A".repeat(3000)));
		aceito(trocar(p, ip(2)));
	}

	@Test
	void ca09_8_passes_de_4000_a_4097_caracteres_dao_401_ou_422_e_a_fronteira_e_o_corpo_de_4096_bytes() {
		// port: test_spec09_passe.py::test_ca09_5_passe_de_4096_caracteres_e_401_e_de_4097_e_422
		int n = 0;
		for (int tamanho : new int[]{4000, 4084, 4085, 4096, 4097}) {
			var r = trocar("a".repeat(tamanho), ip(++n));
			assertThat(status(r)).as("tamanho " + tamanho).isIn(401, 422);
		}
		// "{"passe":""}" tem 12 bytes de moldura: 4084 caracteres fecham 4096 bytes (401) e 4085 passam (422)
		recusado(trocar("a".repeat(4084), ip(10)));
		espera422(trocar("a".repeat(4085), ip(11)), "too_long", "corpo grande demais", "body");
	}

	@Test
	void ca09_8_unicode_no_passe_da_401_sem_ecoar() {
		for (String u : List.of("çãõ-مرحبا-😀", "\u202e\u0000", "\uD83D", "a\u0301".repeat(100))) {
			var r = trocar(u, ip(Math.abs(u.hashCode() % 200) + 1));
			assertThat(status(r)).isIn(401, 422);
			assertThat(texto(r)).doesNotContain("مرحبا");
		}
	}

	// --- o corpo lido com o Jackson (FI-1, regra 5): erro de JSON no formato da regra 3 ---

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "nao e json", "{\"passe\": }", "{\"passe\": \"x\",}", "{\"passe\": \"x\"} lixo", "[1,"})
	void ca09_8_json_malformado_da_422_com_loc_body_e_nunca_grava(String corpo) {
		var r = trocarCru(bytes(corpo));
		assertThat(erros(r)).containsExactly(erro("json_invalid", "JSON decode error", "body"));
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_8_bytes_que_nao_sao_utf8_dao_422_json_decode_error() {
		var r = trocarCru(new byte[]{'{', '"', 'p', 'a', 's', 's', 'e', '"', ':', '"', (byte) 0xFF, '"', '}'});
		assertThat(erros(r)).containsExactly(erro("json_invalid", "JSON decode error", "body"));
	}

	@Test
	void ca09_8_json_que_nao_e_objeto_ou_sem_passe_ou_com_passe_de_outro_tipo_dao_422() {
		assertThat(erros(trocarCru(bytes("[1]")))).containsExactly(erro("model_type", "Input should be an object", "body"));
		assertThat(erros(trocarCru(bytes("null")))).containsExactly(erro("model_type", "Input should be an object", "body"));
		assertThat(erros(trocarCru(bytes("{}")))).containsExactly(erro("missing", "Field required", "body", "passe"));
		assertThat(erros(trocarCru(bytes("{\"passe\": 5}"))))
				.containsExactly(erro("string_type", "Input should be a valid string", "body", "passe"));
		assertThat(erros(trocarCru(bytes("{\"passe\": \"\"}"))))
				.containsExactly(erro("string_too_short", "String should have at least 1 character", "body", "passe"));
		assertThat(jtiUsados()).isEmpty();
	}
}
