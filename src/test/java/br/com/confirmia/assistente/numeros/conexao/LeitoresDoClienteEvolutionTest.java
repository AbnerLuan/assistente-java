package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Leitores puros do ClienteEvolution (spec 07, D11): {@code qrDe}, {@code qrDoEvento} e {@code tokenDe}, sem contexto
 * Spring e sem rede. Portam evolution_admin._qr_de, qr_do_evento e token_de.
 */
class LeitoresDoClienteEvolutionTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String B64 = "iVBORw0KGgoQRSEGREDO000001AAAA";

	private static JsonNode j(String json) {
		return JSON.readTree(json);
	}

	@ParameterizedTest
	@ValueSource(strings = { "png", "jpeg", "webp", "gif" })
	void ca07_11_qrDe_data_url_de_cada_tipo_de_imagem_passa_como_veio(String tipo) {
		String url = "data:image/" + tipo + ";base64," + B64;
		assertThat(ClienteEvolution.qrDe(j("{\"base64\":\"" + url + "\"}"))).isEqualTo(url);
	}

	@Test
	void ca07_11_qrDe_formatos_do_connect_e_do_create() {
		assertThat(ClienteEvolution.qrDe(j("{\"base64\":\"" + B64 + "\"}"))).isEqualTo("data:image/png;base64," + B64);
		assertThat(ClienteEvolution.qrDe(j("{\"qrcode\":{\"base64\":\"" + B64 + "\"}}")))
			.isEqualTo("data:image/png;base64," + B64);
		// o base64 do topo vence o aninhado
		assertThat(ClienteEvolution.qrDe(j("{\"base64\":\"AAAA\",\"qrcode\":{\"base64\":\"BBBB\"}}")))
			.isEqualTo("data:image/png;base64,AAAA");
	}

	@ParameterizedTest
	@ValueSource(strings = { "QUJD", "QUI=", "QQ==" })
	void ca07_11_qrDe_base64_puro_com_ou_sem_preenchimento_ganha_o_prefixo(String b64) {
		assertThat(ClienteEvolution.qrDe(j("{\"base64\":\"" + b64 + "\"}"))).isEqualTo("data:image/png;base64," + b64);
	}

	static Stream<Arguments> invalidos() {
		return Stream.of(
				Arguments.of("{\"base64\":\"data:text/html;base64,PGh0bWw+\"}"),
				Arguments.of("{\"base64\":\"javascript:alert(1)\"}"),
				Arguments.of("{\"base64\":\"data:image/svg+xml;base64,PHN2Zz4=\"}"),
				Arguments.of("{\"base64\":\"data:image/png;base64,\"}"),
				Arguments.of("{\"base64\":\"data:image/png;base64,AAAA\\n<script>\"}"),
				Arguments.of("{\"base64\":\"AAA=AAA\"}"),
				Arguments.of("{\"base64\":\"AAAA===\"}"),
				Arguments.of("{\"base64\":\"lixo com espaço\"}"),
				Arguments.of("{\"base64\":\"<img src=x>\"}"),
				Arguments.of("{\"base64\":\"\"}"),
				Arguments.of("{\"base64\":123}"),
				Arguments.of("{\"base64\":{\"a\":1}}"),
				Arguments.of("{\"base64\":null}"),
				Arguments.of("{\"base64\":[\"AAAA\"]}"),
				Arguments.of("{\"qrcode\":\"x\"}"),
				Arguments.of("{\"qrcode\":{\"base64\":5}}"),
				Arguments.of("{}"),
				Arguments.of("[]"),
				Arguments.of("\"AAAA\""),
				Arguments.of("null"),
				Arguments.of("42"));
	}

	@ParameterizedTest
	@MethodSource("invalidos")
	void ca07_11_qrDe_lixo_tipos_errados_e_vazio_viram_nulo(String json) {
		assertThat(ClienteEvolution.qrDe(j(json))).isNull();
	}

	@Test
	void ca07_11_qrDe_unicode_e_surrogate_nao_passam() {
		assertThat(ClienteEvolution.qrDe(j("{\"base64\":\"AAAA\\u00e9\"}"))).isNull();
		assertThat(ClienteEvolution.qrDe(j("{\"base64\":\"AAAA\\ud83d\\ude00\"}"))).isNull();
		assertThat(ClienteEvolution.qrDe(j("{\"base64\":\"data:image/png;base64,AAAA\\u0000\"}"))).isNull();
	}

	@Test
	void ca07_11_qrDoEvento_aceita_os_tres_formatos() {
		String esperado = "data:image/png;base64," + B64;
		assertThat(ClienteEvolution.qrDoEvento(j("{\"qrcode\":{\"base64\":\"" + B64 + "\"}}"))).isEqualTo(esperado);
		assertThat(ClienteEvolution.qrDoEvento(j("{\"base64\":\"" + B64 + "\"}"))).isEqualTo(esperado);
		assertThat(ClienteEvolution.qrDoEvento(j("{\"qrcode\":\"" + B64 + "\"}"))).isEqualTo(esperado);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "[]", "null", "\"AAAA\"", "7", "{\"qrcode\":7}", "{\"qrcode\":null}", "{\"qrcode\":\"\"}",
			"{\"qrcode\":\"javascript:alert(1)\"}", "{\"qrcode\":{\"base64\":\"data:text/html;base64,AAAA\"}}",
			"{\"qrcode\":[\"AAAA\"]}", "{\"base64\":true}" })
	void ca07_11_qrDoEvento_qualquer_outra_forma_e_nulo(String json) {
		assertThat(ClienteEvolution.qrDoEvento(j(json))).isNull();
	}

	@Test
	void ca07_6_tokenDe_aceita_token_hash_texto_e_hash_apikey() {
		assertThat(ClienteEvolution.tokenDe(j("{\"token\":\"abc\"}"))).isEqualTo("abc");
		assertThat(ClienteEvolution.tokenDe(j("{\"hash\":\"abc\"}"))).isEqualTo("abc");
		assertThat(ClienteEvolution.tokenDe(j("{\"hash\":{\"apikey\":\"abc\"}}"))).isEqualTo("abc");
		// o "token" vence o "hash"
		assertThat(ClienteEvolution.tokenDe(j("{\"token\":\"a\",\"hash\":\"b\"}"))).isEqualTo("a");
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "[]", "null", "\"abc\"", "{\"token\":\"\"}", "{\"token\":7}", "{\"hash\":{}}",
			"{\"hash\":{\"apikey\":\"\"}}", "{\"hash\":{\"apikey\":5}}", "{\"hash\":[\"a\"]}", "{\"hash\":null}" })
	void ca07_6_tokenDe_ausente_vazio_ou_de_tipo_errado_e_nulo(String json) {
		assertThat(ClienteEvolution.tokenDe(j(json))).isNull();
	}
}
