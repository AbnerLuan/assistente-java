package br.com.confirmia.assistente.base.json;

import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O {@code json.loads} do Python: aceita {@code NaN}, {@code Infinity} e {@code -Infinity} crus, inteiros de qualquer
 * tamanho (BigInteger) e recusa lixo depois do valor e texto vazio. Serve às respostas da Anthropic, do serviço e do transcritor
 * e aos campos {@code *_json} do banco.
 */
public final class JsonLoads {

	private static final JsonMapper JSON = JsonMapper.builder()
			.enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
			.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.build();

	private JsonLoads() {
	}

	/** Lança (JacksonException ou IllegalArgumentException) se não for JSON válido, como o ValueError do Python. */
	public static JsonNode ler(String texto) {
		JsonNode no = JSON.readTree(texto);
		if (no == null || no.isMissingNode()) {
			throw new IllegalArgumentException("Expecting value");
		}
		return no;
	}

	public static JsonNode ler(byte[] bytes) {
		JsonNode no = JSON.readTree(bytes);
		if (no == null || no.isMissingNode()) {
			throw new IllegalArgumentException("Expecting value");
		}
		return no;
	}
}
