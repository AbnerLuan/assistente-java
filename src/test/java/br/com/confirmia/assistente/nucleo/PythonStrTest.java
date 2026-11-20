package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.NullNode;

/**
 * CA10.6 e CA10.7 (D5): PythonStr reproduz o str(x) do Python sobre valores JSON (None, True, False, o repr de lista e dict, e
 * real pelo ReprDeFloat). Interface esperada: {@code public static String PythonStr.de(JsonNode valor)}.
 */
class PythonStrTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static JsonNode j(String json) {
		return JSON.readTree(json);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "null|None", "true|True", "false|False", "5|5", "-3|-3", "1.5|1.5", "100.0|100.0", "0.1|0.1",
			"1e16|1e+16", "1e-7|1e-07", "123456789012345678901234567890|123456789012345678901234567890", "\"abc\"|abc",
			"\"it's\"|it's", "\"\"|", "[]|[]", "{}|{}", "[1,\"a\",null,true,[2]]|[1, 'a', None, True, [2]]",
			"{\"a\":1,\"b\":[]}|{'a': 1, 'b': []}", "[\"it's\"]|[\"it's\"]", "[\"ação\"]|['ação']", "[1.0, 2.5]|[1.0, 2.5]",
			"{\"k\":{\"x\":null}}|{'k': {'x': None}}", "[\"a\\nb\"]|['a\\nb']" })
	void ca10_7_str_do_python(String json, String esperado) {
		assertThat(PythonStr.de(j(json))).isEqualTo(esperado == null ? "" : esperado);
	}

	@Test
	void ca10_7_nan_e_infinito_do_python() {
		assertThat(PythonStr.de(DoubleNode.valueOf(Double.NaN))).isEqualTo("nan");
		assertThat(PythonStr.de(DoubleNode.valueOf(Double.POSITIVE_INFINITY))).isEqualTo("inf");
		assertThat(PythonStr.de(DoubleNode.valueOf(Double.NEGATIVE_INFINITY))).isEqualTo("-inf");
	}

	@Test
	void ca10_7_none_para_null_e_ausente() {
		assertThat(PythonStr.de(NullNode.getInstance())).isEqualTo("None");
		assertThat(PythonStr.de(null)).isEqualTo("None");
	}

	@Test
	void ca10_7_lista_profunda_nao_estoura_a_pilha() {
		String json = "[".repeat(400) + "]".repeat(400);
		assertThat(PythonStr.de(j(json))).startsWith("[[[[").endsWith("]]]]");
	}
}
