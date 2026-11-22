package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA15.1 / D5 (spec 15): o leitor ISO e um porte fiel do date.fromisoformat e do datetime.fromisoformat do Python 3.13. Os casos foram
 * conferidos no .venv do repo Python (oraculo), um a um. Sem Spring.
 */
class IsoDoPythonTest {

	@ParameterizedTest
	@ValueSource(strings = { "2026-10-12", "20261012", "2026-W42-1", "2026W421", "2026-W42" })
	void ca15_1_data_aceita_as_formas_do_python(String texto) {
		assertThat(IsoDoPython.data(texto)).isEqualTo(LocalDate.of(2026, 10, 12));
	}

	@Test
	void ca15_1_data_bissexta_e_extremos_e_semana_53() {
		assertThat(IsoDoPython.data("2024-02-29")).isEqualTo(LocalDate.of(2024, 2, 29));
		assertThat(IsoDoPython.data("0001-01-01")).isEqualTo(LocalDate.of(1, 1, 1));
		assertThat(IsoDoPython.data("9999-12-31")).isEqualTo(LocalDate.of(9999, 12, 31));
		assertThat(IsoDoPython.data("2026-W53-1")).isEqualTo(LocalDate.of(2026, 12, 28));
		assertThat(IsoDoPython.data("2026-W52-7")).isEqualTo(LocalDate.of(2026, 12, 27));
		assertThat(IsoDoPython.data("2020-W53-7")).isEqualTo(LocalDate.of(2021, 1, 3));
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026-285", "2026-10", "+2026-10-12", " 2026-10-12", "2026-10-12 ", "0000-01-01", "2026-02-30", "2023-02-29",
			"2026-W00-1", "2026-W01-8", "\u0662\u0660\u0662\u0666-\u0661\u0660-\u0661\u0662", "2026-10-12T00:00", "2026-1012", "202610-12",
			"", "x", "2026-13-01", "16/10/2026" })
	void ca15_1_data_recusa(String texto) {
		assertThatThrownBy(() -> IsoDoPython.data(texto)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void ca15_1_data_nula_e_recusada() {
		assertThatThrownBy(() -> IsoDoPython.data(null)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026-10-12", "2026-10-12T00:00:00" })
	void ca15_1_data_e_hora_so_a_data_vale_meia_noite(String texto) {
		var r = IsoDoPython.dataHora(texto);
		assertThat(r.local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 0, 0));
		assertThat(r.deslocamento()).isNull();
	}

	@Test
	void ca15_1_data_e_hora_separador_qualquer_e_horas_em_varias_formas() {
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 30));
		assertThat(IsoDoPython.dataHora("2026-10-12 09").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 0));
		assertThat(IsoDoPython.dataHora("2026-10-12x0930").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 30));
		assertThat(IsoDoPython.dataHora("20261012T093000").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 30));
		assertThat(IsoDoPython.dataHora("2026-10-12T0930").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 30));
		assertThat(IsoDoPython.dataHora("2026-10-12T09").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 0));
		assertThat(IsoDoPython.dataHora("2026-W42-1T09:00").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 0));
		assertThat(IsoDoPython.dataHora("2026-W42T09").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 0));
	}

	@Test
	void ca15_1_fracao_por_ponto_ou_virgula_e_mais_de_6_digitos_cortados() {
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00,5").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 30, 0, 500_000_000));
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00.1234567").local())
			.isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 30, 0, 123_456_000));
		assertThat(IsoDoPython.dataHora("2026-10-12T23:59:59.9999999").local())
			.isEqualTo(LocalDateTime.of(2026, 10, 12, 23, 59, 59, 999_999_000));
	}

	@Test
	void ca15_1_fusos_z_hh_hhmm_hh_mm_e_com_segundos() {
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00Z").deslocamento()).isEqualTo(ZoneOffset.UTC);
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00.5Z").deslocamento()).isEqualTo(ZoneOffset.UTC);
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00+03").deslocamento()).isEqualTo(ZoneOffset.ofHours(3));
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00+0300").deslocamento()).isEqualTo(ZoneOffset.ofHours(3));
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00-03:00").deslocamento()).isEqualTo(ZoneOffset.ofHours(-3));
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00+05:30").deslocamento()).isEqualTo(ZoneOffset.ofHoursMinutes(5, 30));
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00+03:00:30").deslocamento()).isEqualTo(ZoneOffset.ofHoursMinutesSeconds(3, 0, 30));
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00+03:00:30.5").local()).isEqualTo(LocalDateTime.of(2026, 10, 12, 9, 30));
		assertThat(IsoDoPython.dataHora("2026-10-12T09:30:00+00:00").deslocamento()).isEqualTo(ZoneOffset.UTC);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026-10-12T24:00:00", "2026-10-12T9:30", "2026-10-12T09:60", "2026-10-12T09:30:60", "2026-10-12T25:00",
			"2026-10-12T09:30:00+24:00", "2026-10-12T09:30:00 ", "2026-10-12T09:30:00+3", "2026-10-12T09:30:00,", "2026-10-12T",
			" 2026-10-12T09:00", "2026-10-12T09:00:00.", "lixo", "", "2026-10-1", "2026-10-12Tquebrado", "2026-10-12 25:00:00" })
	void ca15_1_data_e_hora_recusa(String texto) {
		assertThatThrownBy(() -> IsoDoPython.dataHora(texto)).isInstanceOf(IllegalArgumentException.class);
	}
}
