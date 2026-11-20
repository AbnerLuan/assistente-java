package br.com.confirmia.assistente.sessao;

import static br.com.confirmia.assistente.sessao.PasseBase.b64;
import static br.com.confirmia.assistente.sessao.PasseBase.hmac;
import static br.com.confirmia.assistente.sessao.PasseBase.hs256;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA09.5 / D3: o decodificador HS256 do passe com as regras do {@code jwt.decode} do PyJWT 2.15.1, direto, sem Spring:
 * segmentos, base64url canônico, cabeçalho, assinatura antes do payload e payload no leitor {@code json.loads}.
 *
 * <p>
 * Interface de produção esperada:
 * {@code static Optional<Map<String, Object>> ServicoDePasse.decodificar(String passe, String segredo)} (visibilidade de
 * pacote ou pública), vazio para QUALQUER falha ("assinatura ou formato"); o mapa tem as claims como o leitor
 * {@code json.loads} do Python as lê (String, BigInteger, Double, Boolean, null, Map, List), na ordem do payload.
 */
class DecodificadorDoPasseTest {

	private static final String SEGREDO = "segredo-mestre-dos-dois-paineis-com-mais-de-32-bytes";
	private static final String CAB = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
	private static final String PAYLOAD = "{\"sub\":\"admin\",\"iat\":1,\"exp\":61}";
	private static final String ALFABETO = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

	private static boolean aceita(String passe) {
		return ServicoDePasse.decodificar(passe, SEGREDO).isPresent();
	}

	private static String assinarSegmentos(String cabecalho, String payload) {
		String base = cabecalho + "." + payload;
		return base + "." + b64(hmac("HmacSHA256", SEGREDO, base));
	}

	private static String comCabecalho(String cabecalhoJson) {
		return hs256(cabecalhoJson, PAYLOAD, SEGREDO);
	}

	private static String comPayload(byte[] payload) {
		return assinarSegmentos(b64(CAB), b64(payload));
	}

	@Test
	void ca09_5_d3_passe_valido_devolve_as_claims_na_ordem() {
		var claims = ServicoDePasse.decodificar(hs256(CAB, PAYLOAD, SEGREDO), SEGREDO).orElseThrow();
		assertThat(claims.keySet()).containsExactly("sub", "iat", "exp");
		assertThat(claims.get("sub")).isEqualTo("admin");
	}

	@Test
	void ca09_5_d3_assinatura_com_outro_segredo_ou_vazia_ou_truncada_recusa() {
		String valido = hs256(CAB, PAYLOAD, SEGREDO);
		assertThat(ServicoDePasse.decodificar(valido, SEGREDO + " ")).isEmpty();
		assertThat(ServicoDePasse.decodificar(valido, SEGREDO.toUpperCase())).isEmpty();
		assertThat(ServicoDePasse.decodificar(valido, "x".repeat(40))).isEmpty();
		assertThat(aceita(valido.substring(0, valido.length() - 1))).isFalse();
		assertThat(aceita(valido.substring(0, valido.lastIndexOf('.') + 1))).isFalse();
	}

	@Test
	void ca09_5_d3_a_chave_e_o_utf8_do_segredo() {
		String acento = "ç".repeat(16);
		assertThat(ServicoDePasse.decodificar(hs256(CAB, PAYLOAD, acento), acento)).isPresent();
		assertThat(ServicoDePasse.decodificar(hs256(CAB, PAYLOAD, acento), "c".repeat(16))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", ".", "..", "...", "a", "a.b", "a.b.c.d", "   ", "nao-sou-um-jwt", "@@@.@@@.@@@" })
	void ca09_5_d3_formatos_que_nao_sao_tres_segmentos_validos_recusam(String passe) {
		assertThat(aceita(passe)).isFalse();
	}

	@Test
	void ca09_5_d3_um_ponto_a_mais_cai_no_payload_e_reprova_pelo_alfabeto() {
		String valido = hs256(CAB, PAYLOAD, SEGREDO);
		String[] p = valido.split("\\.");
		assertThat(aceita(p[0] + "." + p[1] + "." + p[1] + "." + p[2])).isFalse();
		assertThat(aceita(valido + ".")).isFalse();
		assertThat(aceita("." + valido)).isFalse();
	}

	// --- base64url canônico ---

	@Test
	void ca09_5_d3_bits_finais_diferentes_de_zero_recusam_em_cada_segmento() {
		String[] p = hs256(CAB, PAYLOAD, SEGREDO).split("\\.");
		String sig = p[2];
		int i = ALFABETO.indexOf(sig.charAt(sig.length() - 1));
		String torta = sig.substring(0, sig.length() - 1) + ALFABETO.charAt(i | 1);
		assertThat(aceita(p[0] + "." + p[1] + "." + torta)).isFalse();
		assertThat(aceita(p[0] + "." + p[1] + "." + sig)).isTrue();
		// payload de 30 bytes: 40 caracteres exatos; com 31 bytes sobram 4 bits no último
		String payload = "{\"sub\":\"admin\",\"iat\":1,\"exp\":6}";
		for (int extra = 0; extra < 3; extra++) {
			byte[] bytes = (payload + " ".repeat(extra)).getBytes(StandardCharsets.UTF_8);
			if (bytes.length % 3 == 0) {
				continue;
			}
			String seg = b64(bytes);
			int j = ALFABETO.indexOf(seg.charAt(seg.length() - 1));
			String segTorto = seg.substring(0, seg.length() - 1) + ALFABETO.charAt(j | 1);
			assertThat(aceita(assinarSegmentos(b64(CAB), seg))).isTrue();
			assertThat(aceita(assinarSegmentos(b64(CAB), segTorto))).isFalse();
		}
	}

	@Test
	void ca09_5_d3_padding_so_vale_como_padding_canonico_conferido_no_pyjwt_2_15_1() {
		// conferido no .venv do Python: payload de 43 caracteres + "=" (44, múltiplo de 4) passa; "==" (45), "===" e o
		// cabeçalho de 36 caracteres (já múltiplo de 4) com qualquer "=" recusam
		String cab = b64(CAB);
		String payload = b64(PAYLOAD);
		assertThat(cab.length() % 4).isZero();
		assertThat(payload.length() % 4).isEqualTo(3);
		assertThat(aceita(assinarSegmentos(cab, payload + "="))).as("padding canônico").isTrue();
		assertThat(aceita(assinarSegmentos(cab, payload + "=="))).isFalse();
		assertThat(aceita(assinarSegmentos(cab, payload + "==="))).isFalse();
		assertThat(aceita(assinarSegmentos(cab + "=", payload))).isFalse();
		assertThat(aceita(assinarSegmentos(cab + "==", payload))).isFalse();
		assertThat(aceita(assinarSegmentos(cab + "====", payload))).isFalse();
		assertThat(aceita(assinarSegmentos(cab, payload.substring(0, 8) + "=" + payload.substring(8)))).isFalse();
	}

	@Test
	void ca09_5_d3_fora_do_alfabeto_e_tamanho_resto_1_recusam() {
		String cab = b64(CAB);
		String payload = b64(PAYLOAD);
		assertThat(aceita(assinarSegmentos(cab, "+" + payload.substring(1)))).isFalse();
		assertThat(aceita(assinarSegmentos(cab, "/" + payload.substring(1)))).isFalse();
		assertThat(aceita(assinarSegmentos(cab, " " + payload))).isFalse();
		assertThat(aceita(assinarSegmentos(cab, payload + "\n"))).isFalse();
		assertThat(aceita(assinarSegmentos(cab, "é" + payload))).isFalse();
		assertThat(aceita(assinarSegmentos(cab + "A", payload))).isFalse();
	}

	// --- cabeçalho ---

	@ParameterizedTest
	@ValueSource(strings = { "{\"alg\":\"HS256\",\"crit\":[\"b64\"],\"b64\":true}", "{\"alg\":\"HS256\",\"kid\":\"k\"}",
			"{\"alg\":\"HS256\",\"b64\":true}", "{\"alg\":\"none\",\"alg\":\"HS256\"}", "{\"alg\":\"HS256\",\"x\":NaN}",
			"{ \"alg\" : \"HS256\" }", "{\"typ\":\"qualquer\",\"alg\":\"HS256\"}" })
	void ca09_5_d3_cabecalho_que_passa(String cabecalho) {
		assertThat(aceita(comCabecalho(cabecalho))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"alg\":\"HS256\",\"crit\":[\"b64\"],\"b64\":false}", "{\"alg\":\"HS256\",\"crit\":[\"b64\"]}",
			"{\"alg\":\"HS256\",\"crit\":[]}", "{\"alg\":\"HS256\",\"crit\":\"b64\",\"b64\":true}",
			"{\"alg\":\"HS256\",\"crit\":[1],\"b64\":true}", "{\"alg\":\"HS256\",\"crit\":[\"exp\"],\"exp\":1}",
			"{\"alg\":\"HS256\",\"b64\":false}", "{\"alg\":\"HS256\",\"kid\":1}", "{\"alg\":\"HS256\",\"kid\":null}",
			"{\"alg\":\"HS256\",\"alg\":\"none\"}", "{\"alg\":[\"HS256\"]}", "{\"alg\":null}", "{\"alg\":\"HS256 \"}",
			"{\"alg\":\"hs256\"}", "{\"alg\":\"HS512\"}", "{\"alg\":\"RS256\"}", "{\"alg\":\"none\"}", "{}", "[]", "null",
			"\"HS256\"", "1", "{", "" })
	void ca09_5_d3_cabecalho_que_recusa(String cabecalho) {
		assertThat(aceita(comCabecalho(cabecalho))).isFalse();
	}

	// --- assinatura antes do payload ---

	@Test
	void ca09_5_d3_assinatura_errada_recusa_sem_ler_o_payload_e_payload_ruim_com_assinatura_certa_tambem() {
		String ruim = b64("{\"a\":");
		assertThat(aceita(b64(CAB) + "." + ruim + "." + b64("x"))).isFalse();
		assertThat(aceita(assinarSegmentos(b64(CAB), ruim))).isFalse();
	}

	// --- payload: o leitor json.loads ---

	@Test
	void ca09_5_d3_payload_que_nao_e_objeto_recusa() {
		for (String p : new String[] { "[1]", "\"admin\"", "1", "null", "true", "[]" }) {
			assertThat(aceita(comPayload(p.getBytes(StandardCharsets.UTF_8)))).as(p).isFalse();
		}
	}

	@Test
	void ca09_5_d3_nan_e_infinity_sao_aceitos_e_chave_repetida_fica_com_a_ultima() {
		var claims = ServicoDePasse
			.decodificar(comPayload("{\"sub\":\"root\",\"sub\":\"admin\",\"x\":NaN,\"y\":-Infinity}".getBytes(StandardCharsets.UTF_8)),
					SEGREDO)
			.orElseThrow();
		assertThat(claims.get("sub")).isEqualTo("admin");
		assertThat(((Number) claims.get("x")).doubleValue()).isNaN();
		assertThat(ServicoDePasse.decodificar(comPayload("{\"sub\":\"admin\",\"sub\":\"root\"}".getBytes(StandardCharsets.UTF_8)),
				SEGREDO).orElseThrow().get("sub")).isEqualTo("root");
	}

	@Test
	void ca09_5_d3_inteiro_de_4300_digitos_vale_e_de_4301_recusa() {
		assertThat(aceita(comPayload(("{\"x\":" + "9".repeat(4300) + "}").getBytes(StandardCharsets.UTF_8)))).isTrue();
		assertThat(aceita(comPayload(("{\"x\":" + "9".repeat(4301) + "}").getBytes(StandardCharsets.UTF_8)))).isFalse();
	}

	@Test
	void ca09_5_d3_aninhamento_fundo_e_erro_e_o_raso_passa() {
		assertThat(aceita(comPayload(("{\"x\":" + "[".repeat(100) + "]".repeat(100) + "}").getBytes(StandardCharsets.UTF_8))))
			.isTrue();
		assertThat(aceita(comPayload(("{\"x\":" + "[".repeat(5000) + "]".repeat(5000) + "}").getBytes(StandardCharsets.UTF_8))))
			.isFalse();
		assertThat(aceita(comPayload(("{\"x\":" + "[".repeat(200_000)).getBytes(StandardCharsets.UTF_8)))).isFalse();
	}

	@Test
	void ca09_5_d3_texto_utf8_com_bom_aparado_e_surrogate_cru_aceito_e_utf8_invalido_e_utf16_recusam() {
		byte[] json = PAYLOAD.getBytes(StandardCharsets.UTF_8);
		byte[] comBom = new byte[json.length + 3];
		comBom[0] = (byte) 0xEF;
		comBom[1] = (byte) 0xBB;
		comBom[2] = (byte) 0xBF;
		System.arraycopy(json, 0, comBom, 3, json.length);
		assertThat(aceita(comPayload(comBom))).isTrue();
		byte[] antes = "{\"x\":\"".getBytes(StandardCharsets.UTF_8);
		byte[] surrogate = new byte[antes.length + 3 + 2];
		System.arraycopy(antes, 0, surrogate, 0, antes.length);
		surrogate[antes.length] = (byte) 0xED;
		surrogate[antes.length + 1] = (byte) 0xA0;
		surrogate[antes.length + 2] = (byte) 0x80;
		surrogate[antes.length + 3] = '"';
		surrogate[antes.length + 4] = '}';
		assertThat(aceita(comPayload(surrogate))).isTrue();
		assertThat(aceita(comPayload(new byte[] { '{', (byte) 0xFF, '}' }))).isFalse();
		assertThat(aceita(comPayload(PAYLOAD.getBytes(StandardCharsets.UTF_16LE)))).isFalse();
		assertThat(aceita(comPayload(PAYLOAD.getBytes(StandardCharsets.UTF_16BE)))).isFalse();
		assertThat(aceita(comPayload(PAYLOAD.getBytes(StandardCharsets.UTF_16)))).isFalse();
		assertThat(aceita(comPayload(PAYLOAD.getBytes(java.nio.charset.Charset.forName("UTF-32"))))).isFalse();
	}

	@Test
	void ca09_5_d3_unicode_nas_claims_e_lido() {
		Map<String, Object> claims = ServicoDePasse
			.decodificar(comPayload("{\"sub\":\"çã😀\"}".getBytes(StandardCharsets.UTF_8)), SEGREDO)
			.orElseThrow();
		assertThat(claims.get("sub")).isEqualTo("çã😀");
	}

	@Test
	void ca09_5_d3_nunca_lanca_com_lixo() {
		java.util.Random r = new java.util.Random(7);
		String valido = hs256(CAB, PAYLOAD, SEGREDO);
		for (int i = 0; i < 4000; i++) {
			char[] c = valido.toCharArray();
			for (int m = 0; m < 1 + r.nextInt(3); m++) {
				c[r.nextInt(c.length)] = (char) (r.nextInt(3) == 0 ? r.nextInt(0x2000) : "A_-=.Z9+/ ".charAt(r.nextInt(10)));
			}
			String torto = new String(c);
			assertThat(ServicoDePasse.decodificar(torto, SEGREDO)).isNotNull();
		}
	}
}
