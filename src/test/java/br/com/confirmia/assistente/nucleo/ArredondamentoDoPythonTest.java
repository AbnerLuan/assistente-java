package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CA15.4 / D6 (spec 15): round do CPython (valor binario exato, meio-par). Valores do oraculo (round(...) no .venv). Sem Spring. */
class ArredondamentoDoPythonTest {

	@Test
	void ca15_4_round_com_casas_pelo_valor_binario_exato() {
		assertThat(ArredondamentoDoPython.round(0.25, 1)).isEqualTo(0.2);
		assertThat(ArredondamentoDoPython.round(0.35, 1)).isEqualTo(0.3);
		assertThat(ArredondamentoDoPython.round(0.05, 1)).isEqualTo(0.1);
		assertThat(ArredondamentoDoPython.round(0.15, 1)).isEqualTo(0.1);
		assertThat(ArredondamentoDoPython.round(2.675, 2)).isEqualTo(2.67);
		assertThat(ArredondamentoDoPython.round(1e16, 1)).isEqualTo(1e16);
		assertThat(ArredondamentoDoPython.round(1.0 / 3, 4)).isEqualTo(0.3333);
		assertThat(ArredondamentoDoPython.round(0.0, 1)).isEqualTo(0.0);
	}

	@Test
	void ca15_4_round_sem_casas_e_meio_par() {
		assertThat(ArredondamentoDoPython.inteiro(2500.5)).isEqualTo(2500L);
		assertThat(ArredondamentoDoPython.inteiro(2501.5)).isEqualTo(2502L);
		assertThat(ArredondamentoDoPython.inteiro(0.5)).isEqualTo(0L);
		assertThat(ArredondamentoDoPython.inteiro(1.5)).isEqualTo(2L);
		assertThat(ArredondamentoDoPython.inteiro(4200.0)).isEqualTo(4200L);
		assertThat(ArredondamentoDoPython.inteiro(-2.5)).isEqualTo(-2L);
	}
}
