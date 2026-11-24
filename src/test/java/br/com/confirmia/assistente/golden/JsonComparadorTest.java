package br.com.confirmia.assistente.golden;

import static br.com.confirmia.assistente.golden.JsonComparador.assertJsonIgual;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** CA22c.1. */
class JsonComparadorTest {

	@Test
	void chaves_em_ordem_diferente_passam_em_qualquer_nivel() {
		assertThatCode(() -> assertJsonIgual("{\"a\":1,\"b\":{\"x\":[{\"p\":1,\"q\":2}],\"y\":null}}",
				"{\"b\":{\"y\":null,\"x\":[{\"q\":2,\"p\":1}]},\"a\":1}")).doesNotThrowAnyException();
	}

	@Test
	void valor_diferente_cita_o_caminho() {
		assertThatThrownBy(() -> assertJsonIgual("{\"itens\":[{\"status\":\"a\"},{\"status\":\"b\"},{\"status\":\"c\"}]}",
				"{\"itens\":[{\"status\":\"a\"},{\"status\":\"b\"},{\"status\":\"d\"}]}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.itens[2].status");
	}

	@Test
	void chave_a_mais_e_chave_faltando_citam_o_caminho() {
		assertThatThrownBy(() -> assertJsonIgual("{\"a\":{\"b\":1}}", "{\"a\":{\"b\":1,\"c\":2}}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.a.c");
		assertThatThrownBy(() -> assertJsonIgual("{\"a\":{\"b\":1,\"c\":2}}", "{\"a\":{\"b\":1}}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.a.c");
	}

	@Test
	void elemento_de_lista_a_mais_faltando_ou_fora_de_ordem_reprova() {
		assertThatThrownBy(() -> assertJsonIgual("{\"l\":[1,2]}", "{\"l\":[1,2,3]}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.l[2]");
		assertThatThrownBy(() -> assertJsonIgual("{\"l\":[1,2,3]}", "{\"l\":[1,2]}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.l[2]");
		assertThatThrownBy(() -> assertJsonIgual("{\"l\":[1,2]}", "{\"l\":[2,1]}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.l[0]");
	}

	@Test
	void tipo_diferente_reprova() {
		assertThatThrownBy(() -> assertJsonIgual("{\"a\":1}", "{\"a\":\"1\"}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.a");
		assertThatThrownBy(() -> assertJsonIgual("{\"a\":null}", "{\"a\":{}}"))
				.isInstanceOf(AssertionError.class).hasMessageContaining("$.a");
	}
}
