package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * CA15.4 (spec 15), unitario: mediana, p90 e arredondamento do Python. Port: test_spec14_indicadores.py::test_ca14_1_mediana_e_p90 (sem
 * expandir o parametrize: uma linha por caso) e os valores de _tempos_ms conferidos no oraculo.
 */
class EstatisticaTest {

	static Stream<Arguments> casos() {
		return Stream.of(Arguments.of(List.of(), null, null), Arguments.of(List.of(7.0), 7.0, 7.0),
				Arguments.of(List.of(10.0, 20.0), 15.0, 19.0), Arguments.of(List.of(1.0, 2.0, 3.0), 2.0, 2.8),
				Arguments.of(List.of(4.0, 1.0, 3.0, 2.0), 2.5, 3.7), Arguments.of(List.of(0.0, 0.0, 0.0), 0.0, 0.0),
				Arguments.of(List.of(1.0, 2.0), 1.5, 1.9), Arguments.of(List.of(0.1, 0.2, 0.4), 0.2, 0.4),
				Arguments.of(List.of(2500.5), 2500.5, 2500.5));
	}

	// port: test_spec14_indicadores.py::test_ca14_1_mediana_e_p90
	@ParameterizedTest
	@MethodSource("casos")
	void ca15_4_mediana_e_p90_da_tabela(List<Double> valores, Double mediana, Double p90) {
		var r = Estatistica.tempos(valores);
		assertThat(r.amostras()).isEqualTo(valores.size());
		assertThat(r.medianaS()).isEqualTo(mediana);
		assertThat(r.p90S()).isEqualTo(p90);
	}

	@Test
	void ca15_4_percentil_interpola_linearmente_e_nao_muta_a_entrada() {
		var entrada = new java.util.ArrayList<>(List.of(4.0, 1.0, 3.0, 2.0));
		assertThat(Estatistica.percentil(entrada, 0.5)).isEqualTo(2.5);
		assertThat(entrada).containsExactly(4.0, 1.0, 3.0, 2.0);
		assertThat(Estatistica.percentil(List.of(), 0.9)).isNull();
		assertThat(Estatistica.percentil(List.of(10.0, 20.0, 60.0, 120.0), 0.9)).isEqualTo(102.00000000000001);
	}

	@Test
	void ca15_4_duracao_ms_e_inteira_meio_par() {
		var r = Estatistica.temposMs(List.of(500L, 1000L, 2000L, 3000L, 5000L));
		assertThat(r.mediana()).isEqualTo(2000L);
		assertThat(r.p90()).isEqualTo(4200L);
		assertThat(r.amostras()).isEqualTo(5);
		var vazio = Estatistica.temposMs(List.of());
		assertThat(vazio.mediana()).isNull();
		assertThat(vazio.p90()).isNull();
		assertThat(vazio.amostras()).isZero();
		// mediana de [2500, 2501] = 2500.5 -> 2500; de [2501, 2502] = 2501.5 -> 2502 (round do Python, nao Math.round)
		assertThat(Estatistica.temposMs(List.of(2500L, 2501L)).mediana()).isEqualTo(2500L);
		assertThat(Estatistica.temposMs(List.of(2501L, 2502L)).mediana()).isEqualTo(2502L);
	}
}
