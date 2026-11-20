package br.com.confirmia.assistente.custos;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** CA10.12 (D9, custos.py:48-66): só inteiro JSON maior que zero conta; bool, real, texto, null, negativo e ausente valem 0. */
class ContagensDeUsoTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static JsonNode j(String json) {
		return JSON.readTree(json);
	}

	private static long n(Object valor) {
		return ((Number) valor).longValue();
	}

	@Test
	void ca10_12_inteiros_positivos_contam_nos_cinco_campos() {
		var c = ContagensDeUso.de(j("{\"input_tokens\":11,\"cache_read_input_tokens\":22,\"cache_creation_input_tokens\":33,"
				+ "\"output_tokens\":44,\"server_tool_use\":{\"web_search_requests\":5}}"));
		assertThat(n(c.tokensEntrada())).isEqualTo(11);
		assertThat(n(c.tokensCacheLido())).isEqualTo(22);
		assertThat(n(c.tokensCacheGravado())).isEqualTo(33);
		assertThat(n(c.tokensSaida())).isEqualTo(44);
		assertThat(n(c.buscasWeb())).isEqualTo(5);
	}

	// port: test_campos_ruins_no_usage_viram_zero
	@ParameterizedTest
	@ValueSource(strings = { "null", "true", "false", "1.5", "2.0", "\"7\"", "-3", "0", "[]", "{}", "[1]" })
	void ca10_12_valor_que_nao_e_inteiro_positivo_conta_zero(String valor) {
		var c = ContagensDeUso.de(j("{\"input_tokens\":" + valor + ",\"cache_read_input_tokens\":" + valor
				+ ",\"cache_creation_input_tokens\":" + valor + ",\"output_tokens\":" + valor
				+ ",\"server_tool_use\":{\"web_search_requests\":" + valor + "}}"));
		assertThat(n(c.tokensEntrada())).isZero();
		assertThat(n(c.tokensCacheLido())).isZero();
		assertThat(n(c.tokensCacheGravado())).isZero();
		assertThat(n(c.tokensSaida())).isZero();
		assertThat(n(c.buscasWeb())).isZero();
	}

	// port: test_usage_sem_atributos_e_none
	@ParameterizedTest
	@ValueSource(strings = { "{}", "null", "\"x\"", "[]", "5", "{\"server_tool_use\":null}", "{\"server_tool_use\":\"x\"}",
			"{\"server_tool_use\":[]}", "{\"server_tool_use\":{}}" })
	void ca10_12_usage_ausente_ou_sem_campos_da_tudo_zero(String usage) {
		var c = ContagensDeUso.de(j(usage));
		assertThat(n(c.tokensEntrada()) + n(c.tokensCacheLido()) + n(c.tokensCacheGravado()) + n(c.tokensSaida())
				+ n(c.buscasWeb())).isZero();
	}

	@Test
	void ca10_12_usage_java_null_da_tudo_zero() {
		var c = ContagensDeUso.de(null);
		assertThat(n(c.tokensEntrada()) + n(c.buscasWeb())).isZero();
	}

	@Test
	void ca10_12_so_o_campo_ruim_zera_os_outros_continuam() {
		var c = ContagensDeUso.de(j("{\"input_tokens\":10,\"cache_read_input_tokens\":null,\"output_tokens\":true}"));
		assertThat(n(c.tokensEntrada())).isEqualTo(10);
		assertThat(n(c.tokensCacheLido())).isZero();
		assertThat(n(c.tokensSaida())).isZero();
	}
}
