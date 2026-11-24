package br.com.confirmia.assistente.custos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * D1/D8 da spec 06: as funções puras de {@code custos.py:98-103}. {@code dias_do_periodo(hoje, dias)} devolve os
 * {@code dias} últimos dias em ordem crescente, terminando em {@code hoje}, como texto ISO; {@code inicio_do_mes(hoje)} é o
 * dia 1. Interface esperada: {@code RelatorioDeCustos#diasDoPeriodo(LocalDate, int): List<String>} e
 * {@code RelatorioDeCustos#inicioDoMes(LocalDate): LocalDate}, ambos estáticos e públicos.
 */
class RelatorioDeCustosTest {

	@Test
	void d8_um_dia_e_so_hoje() {
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2026, 10, 15), 1)).containsExactly("2026-10-15");
	}

	@Test
	void d8_sete_dias_terminam_hoje_em_ordem_crescente() {
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2026, 10, 15), 7)).containsExactly("2026-10-09", "2026-10-10",
				"2026-10-11", "2026-10-12", "2026-10-13", "2026-10-14", "2026-10-15");
	}

	@Test
	void d8_a_virada_do_mes() {
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2026, 11, 3), 5)).containsExactly("2026-10-30", "2026-10-31",
				"2026-11-01", "2026-11-02", "2026-11-03");
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2026, 3, 2), 4)).containsExactly("2026-02-27", "2026-02-28",
				"2026-03-01", "2026-03-02");
	}

	@Test
	void d8_a_virada_do_ano() {
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2027, 1, 2), 5)).containsExactly("2026-12-29", "2026-12-30",
				"2026-12-31", "2027-01-01", "2027-01-02");
	}

	@Test
	void d8_ano_bissexto_tem_29_de_fevereiro() {
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2028, 3, 1), 3)).containsExactly("2028-02-28", "2028-02-29",
				"2028-03-01");
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2100, 3, 1), 3)).as("2100 não é bissexto")
				.containsExactly("2100-02-27", "2100-02-28", "2100-03-01");
	}

	@Test
	void d8_366_dias_atravessam_o_ano_inteiro_sem_repetir() {
		var lista = RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2026, 10, 15), 366);
		assertThat(lista).hasSize(366).doesNotHaveDuplicates().isSorted();
		assertThat(lista.getFirst()).isEqualTo("2025-10-15");
		assertThat(lista.getLast()).isEqualTo("2026-10-15");
	}

	@Test
	void d8_o_ano_do_texto_tem_quatro_digitos_e_zeros_a_esquerda() {
		assertThat(RelatorioDeCustos.diasDoPeriodo(LocalDate.of(2026, 1, 2), 2)).containsExactly("2026-01-01", "2026-01-02");
	}

	static Stream<Arguments> meses() {
		return Stream.of(Arguments.of(LocalDate.of(2026, 10, 15), LocalDate.of(2026, 10, 1)),
				Arguments.of(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 1)),
				Arguments.of(LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 1)),
				Arguments.of(LocalDate.of(2028, 2, 29), LocalDate.of(2028, 2, 1)),
				Arguments.of(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 1)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("meses")
	void d8_inicio_do_mes_e_o_dia_1(LocalDate hoje, LocalDate esperado) {
		assertThat(RelatorioDeCustos.inicioDoMes(hoje)).isEqualTo(esperado);
	}
}
