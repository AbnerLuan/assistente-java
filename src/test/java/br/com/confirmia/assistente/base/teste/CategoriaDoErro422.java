package br.com.confirmia.assistente.base.teste;

/**
 * O 422 de validação só leva {@code loc} e {@code msg} (FI-1, regra 2). Os testes que conferem "qual foi o erro" usam esta
 * categoria, deduzida da {@code msg}, com os nomes que o pydantic dava ao {@code type}.
 */
public final class CategoriaDoErro422 {

	private CategoriaDoErro422() {
	}

	public static String de(String msg) {
		if (msg.equals("Field required")) {
			return "missing";
		}
		if (msg.equals("JSON decode error")) {
			return "json_invalid";
		}
		if (msg.startsWith("String should have at most")) {
			return "string_too_long";
		}
		if (msg.startsWith("String should have at least")) {
			return "string_too_short";
		}
		if (msg.startsWith("String should match pattern")) {
			return "string_pattern_mismatch";
		}
		if (msg.startsWith("Input should be a valid string, unable to parse raw data")) {
			return "string_unicode";
		}
		if (msg.equals("Input should be a valid string")) {
			return "string_type";
		}
		if (msg.equals("Input should be a valid integer")) {
			return "int_type";
		}
		if (msg.startsWith("Input should be a valid integer, unable to parse")) {
			return "int_parsing";
		}
		if (msg.equals("Input should be a valid boolean")) {
			return "bool_type";
		}
		if (msg.startsWith("Input should be a valid boolean, unable to interpret")) {
			return "bool_parsing";
		}
		if (msg.startsWith("Input should be greater than or equal to")) {
			return "greater_than_equal";
		}
		if (msg.startsWith("Input should be less than or equal to")) {
			return "less_than_equal";
		}
		if (msg.equals("Extra inputs are not permitted")) {
			return "extra_forbidden";
		}
		if (msg.equals("Input should be a valid list")) {
			return "list_type";
		}
		if (msg.equals("Input should be a valid dictionary")) {
			return "dict_type";
		}
		if (msg.equals("Input should be a valid dictionary or object to extract fields from")) {
			return "model_attributes_type";
		}
		if (msg.startsWith("Input should be '")) {
			return "literal_error";
		}
		if (msg.startsWith("List should have at most")) {
			return "too_long";
		}
		if (msg.equals("Input should be a valid number")) {
			return "float_type";
		}
		if (msg.equals("Input should be a finite number")) {
			return "finite_number";
		}
		if (msg.equals("Input should be an object")) {
			return "model_type";
		}
		if (msg.equals("corpo grande demais")) {
			return "too_long";
		}
		if (msg.equals("Content-Length inválido")) {
			return "value_error";
		}
		if (msg.startsWith("Value error")) {
			return "value_error";
		}
		return "outro";
	}
}
