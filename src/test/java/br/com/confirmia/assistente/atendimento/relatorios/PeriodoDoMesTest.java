package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;

import org.junit.jupiter.api.Test;

/** CAR.21 (spec R, R4, D1): o período do mensal, função pura. */
class PeriodoDoMesTest {

	private static final YearMonth DEZEMBRO = YearMonth.of(2026, 12);

	@Test
	void mes_inteiro_depois_do_teste_cobre_o_mes_todo() {
		var periodo = PeriodoDoMes.periodo(DEZEMBRO, LocalDate.of(2026, 11, 13)).orElseThrow();
		assertThat(periodo.desde()).isEqualTo(LocalDate.of(2026, 12, 1));
		assertThat(periodo.ate()).isEqualTo(LocalDate.of(2026, 12, 31));
	}

	@Test
	void teste_que_termina_dentro_do_mes_comeca_o_mensal_no_dia_seguinte() {
		var periodo = PeriodoDoMes.periodo(DEZEMBRO, LocalDate.of(2026, 12, 9)).orElseThrow();
		assertThat(periodo.desde()).isEqualTo(LocalDate.of(2026, 12, 10));
		assertThat(periodo.ate()).isEqualTo(LocalDate.of(2026, 12, 31));
	}

	@Test
	void mes_sem_nenhum_dia_depois_do_teste_nao_tem_mensal() {
		assertThat(PeriodoDoMes.periodo(DEZEMBRO, LocalDate.of(2026, 12, 31))).isEmpty();
		assertThat(PeriodoDoMes.periodo(DEZEMBRO, LocalDate.of(2027, 1, 3))).isEmpty();
	}

	@Test
	void fim_do_teste_e_o_da_assinatura_ou_o_dia_30_contado_do_inicio() {
		assertThat(PeriodoDoMes.fimDoTeste(LocalDate.of(2026, 12, 5), null)).isEqualTo(LocalDate.of(2027, 1, 3));
		assertThat(PeriodoDoMes.fimDoTeste(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 12, 9))).isEqualTo(LocalDate.of(2026, 12, 9));
		// início em 5/12: o teste só acaba em 3/1, então dezembro não tem mensal
		assertThat(PeriodoDoMes.periodo(DEZEMBRO, PeriodoDoMes.fimDoTeste(LocalDate.of(2026, 12, 5), null))).isEmpty();
	}
}
