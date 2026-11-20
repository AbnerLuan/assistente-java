package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.math.BigInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.BigIntegerNode;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.NullNode;

/**
 * CA10.6 e CA10.7 (D5): PythonInt reproduz o int(x) do Python sobre valores JSON: real trunca, true vale 1, texto com espaço em
 * volta, sublinhado entre dígitos ou dígito Unicode decimal converte, e as mensagens de erro exatas. Interface esperada:
 * {@code public static BigInteger PythonInt.de(JsonNode valor)}, que lança RuntimeException com a mensagem do Python.
 */
class PythonIntTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static JsonNode j(String json) {
		return JSON.readTree(json);
	}

	private static String erroDe(JsonNode valor) {
		Throwable t = catchThrowable(() -> PythonInt.de(valor));
		assertThat(t).as("deveria lançar").isInstanceOf(RuntimeException.class);
		return t.getMessage();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "5|5", "0|0", "-7|-7", "1.9|1", "-1.9|-1", "0.5|0", "-0.5|0", "1e3|1000", "true|1", "false|0",
			"\"42\"|42", "\"  42  \"|42", "\"4_2\"|42", "\"+5\"|5", "\"-5\"|-5", "\"٤٢\"|42", "\" 42　\"|42", "\"007\"|7",
			"\"1_000_000\"|1000000", "99999999999999999999|99999999999999999999" })
	void ca10_6_converte_como_o_int_do_python(String json, String esperado) {
		assertThat(PythonInt.de(j(json))).isEqualTo(new BigInteger(esperado));
	}

	@Test
	void ca10_6_real_enorme_vira_o_inteiro_exato_do_double() {
		assertThat(PythonInt.de(j("1e30"))).isEqualTo(new BigDecimal(1e30).toBigInteger());
		assertThat(PythonInt.de(j("-1e30"))).isEqualTo(new BigDecimal(-1e30).toBigInteger());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "\"abc\"|abc", "\"3.0\"|3.0", "\"\"|", "\"0x10\"|0x10", "\"1__0\"|1__0", "\"_1\"|_1",
			"\"1_\"|1_", "\"1e3\"|1e3", "\"- 5\"|- 5", "\"５.\"|５." })
	void ca10_7_texto_que_nao_converte_da_o_invalid_literal_com_o_repr(String json, String conteudo) {
		String esperado = "invalid literal for int() with base 10: '" + (conteudo == null ? "" : conteudo) + "'";
		assertThat(erroDe(j(json))).isEqualTo(esperado);
	}

	@Test
	void ca10_7_texto_so_de_espacos_da_o_invalid_literal_com_os_espacos() {
		assertThat(erroDe(j("\"  \""))).isEqualTo("invalid literal for int() with base 10: '  '");
	}

	@Test
	void ca10_7_texto_com_aspa_simples_usa_aspas_duplas_no_repr() {
		assertThat(erroDe(j("\"it's\""))).isEqualTo("invalid literal for int() with base 10: \"it's\"");
	}

	@Test
	void ca10_7_nan_e_infinito_dao_as_mensagens_do_python() {
		assertThat(erroDe(DoubleNode.valueOf(Double.NaN))).isEqualTo("cannot convert float NaN to integer");
		assertThat(erroDe(DoubleNode.valueOf(Double.POSITIVE_INFINITY))).isEqualTo("cannot convert float infinity to integer");
		assertThat(erroDe(DoubleNode.valueOf(Double.NEGATIVE_INFINITY))).isEqualTo("cannot convert float infinity to integer");
	}

	@Test
	void ca10_7_null_lista_e_objeto_dao_a_mensagem_do_tipo() {
		String base = "int() argument must be a string, a bytes-like object or a real number, not '";
		assertThat(erroDe(NullNode.getInstance())).isEqualTo(base + "NoneType'");
		assertThat(erroDe(null)).isEqualTo(base + "NoneType'");
		assertThat(erroDe(j("[]"))).isEqualTo(base + "list'");
		assertThat(erroDe(j("[1,2]"))).isEqualTo(base + "list'");
		assertThat(erroDe(j("{}"))).isEqualTo(base + "dict'");
		assertThat(erroDe(j("{\"a\":1}"))).isEqualTo(base + "dict'");
	}

	@Test
	void ca10_7_inteiro_gigante_nao_estoura() {
		var enorme = new BigInteger("9".repeat(400));
		assertThat(PythonInt.de(BigIntegerNode.valueOf(enorme))).isEqualTo(enorme);
	}
}
