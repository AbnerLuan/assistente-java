package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CAF1.1 e CAF1.2 da spec fix-modelos-sem-forcado: a regra única de modelo que aceita ferramenta forçada. */
class ModeloComFerramentaForcadaTest {

	@ParameterizedTest
	@ValueSource(strings = {"claude-sonnet-5-5", "claude-opus-5-5", "claude-fable-5-1", "claude-fable-5-2", "claude-mythos-5-1",
			"claude-mythos-5-2", "claude-sonnet-5-5-20260601", "claude-opus-5-5-20260101", "claude-mythos-5-2-20270101"})
	void caf1_1_recusa_os_modelos_sem_forcado_e_as_variantes_com_sufixo(String id) {
		assertThat(ModeloComFerramentaForcada.aceita(id)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = {"claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5", "claude-opus-4-5", "claude-sonnet-4-6", "claude-fable-5",
			"claude-sonnet-5-50", "claude-opus-5-5x", "claude-sonnet-5-20260601", "modelo-falso"})
	void caf1_1_aceita_os_demais_inclusive_ids_que_so_comecam_parecido(String id) {
		assertThat(ModeloComFerramentaForcada.aceita(id)).isTrue();
	}

	@Test
	void caf1_2_filtrar_tira_so_os_recusados_e_mantem_a_ordem() {
		var lista = List.of(new Modelo("claude-sonnet-5", "a"), new Modelo("claude-opus-5-5", "b"), new Modelo("claude-opus-5", "c"),
				new Modelo("claude-fable-5-1-20260101", "d"), new Modelo("claude-haiku-4-5", "e"));
		assertThat(ModeloComFerramentaForcada.filtrar(lista)).extracting(Modelo::id).containsExactly("claude-sonnet-5", "claude-opus-5",
				"claude-haiku-4-5");
	}
}
