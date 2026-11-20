package br.com.confirmia.assistente.custos;

import java.math.BigInteger;

import tools.jackson.databind.JsonNode;

/**
 * Tokens e buscas de um {@code usage} da Anthropic, no formato das colunas de {@code uso} (custos.py:48-66): cada campo vale
 * se for inteiro JSON maior que zero; bool, real, texto, null, negativo ou ausente valem 0. Inteiro acima de 2^63-1 fica como
 * é (BigInteger): quem grava é que falha, como o OverflowError do sqlite3.
 */
public record ContagensDeUso(BigInteger tokensEntrada, BigInteger tokensCacheLido, BigInteger tokensCacheGravado,
		BigInteger tokensSaida, BigInteger buscasWeb) {

	public static ContagensDeUso de(JsonNode usage) {
		JsonNode servidor = campo(usage, "server_tool_use");
		return new ContagensDeUso(numero(campo(usage, "input_tokens")), numero(campo(usage, "cache_read_input_tokens")),
				numero(campo(usage, "cache_creation_input_tokens")), numero(campo(usage, "output_tokens")),
				numero(campo(servidor, "web_search_requests")));
	}

	private static JsonNode campo(JsonNode objeto, String nome) {
		return objeto != null && objeto.isObject() ? objeto.get(nome) : null;
	}

	private static BigInteger numero(JsonNode valor) {
		if (valor != null && valor.isIntegralNumber() && valor.bigIntegerValue().signum() > 0) {
			return valor.bigIntegerValue();
		}
		return BigInteger.ZERO;
	}
}
