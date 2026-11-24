package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.base.erro.ErroInternoDoPython;

/**
 * CA15.1, CA15.2, CA15.11 e D10 (spec 15), unitario: PeriodoDosIndicadores (periodo, anterior, limites, extremos). O "hoje" e passado
 * pelo teste (na rota vem do Clock). Sem Spring.
 */
class PeriodoDosIndicadoresTest {

	static final LocalDate HOJE = LocalDate.of(2026, 10, 16);

	private static PeriodoDosIndicadores.Periodo p(String desde, String ate) {
		return PeriodoDosIndicadores.periodo(desde, ate, HOJE);
	}

	@Test
	void ca15_1_padrao_sao_os_ultimos_7_dias_ate_hoje() {
		var r = p(null, null);
		assertThat(r.desde()).isEqualTo(LocalDate.of(2026, 10, 10));
		assertThat(r.ate()).isEqualTo(HOJE);
		assertThat(r.dias()).isEqualTo(7);
	}

	@Test
	void ca15_1_so_desde_no_futuro_da_20_a_20_e_so_ate_da_10_a_16() {
		var f = p("2026-10-20", null);
		assertThat(f.desde()).isEqualTo(LocalDate.of(2026, 10, 20));
		assertThat(f.ate()).isEqualTo(LocalDate.of(2026, 10, 20));
		var a = p(null, "2026-10-16");
		assertThat(a.desde()).isEqualTo(LocalDate.of(2026, 10, 10));
		assertThat(a.ate()).isEqualTo(HOJE);
		var passado = p("2026-10-01", null);
		assertThat(passado.ate()).isEqualTo(HOJE);
	}

	@Test
	void ca15_1_espacos_e_vazio_valem_como_ausente_e_formas_do_python() {
		assertThat(p(" 2026-10-12 ", "2026-10-12").desde()).isEqualTo(LocalDate.of(2026, 10, 12));
		assertThat(p("", null).dias()).isEqualTo(7);
		assertThat(p("   ", "   ").dias()).isEqualTo(7);
		assertThat(p("20261012", "2026-W42-1").desde()).isEqualTo(LocalDate.of(2026, 10, 12));
		assertThat(p("20261012", "2026-W42-1").dias()).isEqualTo(1);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			2026-13-01|2026-10-16|desde deve ser uma data AAAA-MM-DD
			2026-02-30|2026-03-01|desde deve ser uma data AAAA-MM-DD
			16/10/2026|2026-10-16|desde deve ser uma data AAAA-MM-DD
			2026-10-16T00:00:00|2026-10-16|desde deve ser uma data AAAA-MM-DD
			2026-10-16; DROP TABLE mensagem|2026-10-16|desde deve ser uma data AAAA-MM-DD
			2026-10-16|amanhã|ate deve ser uma data AAAA-MM-DD
			lixo|amanhã|desde deve ser uma data AAAA-MM-DD
			2026-10-17|2026-10-16|desde deve ser igual ou anterior a ate
			2026-07-18|2026-10-16|o período tem no máximo 90 dias
			""")
	void ca15_1_periodo_invalido_com_o_texto_do_python(String desde, String ate, String texto) {
		assertThatThrownBy(() -> p(desde, ate)).isInstanceOf(PeriodoDosIndicadores.PeriodoInvalido.class).hasMessage(texto);
	}

	@Test
	void ca15_1_90_dias_passam_e_91_nao() {
		assertThat(p("2026-07-19", "2026-10-16").dias()).isEqualTo(90);
		assertThatThrownBy(() -> p("2026-07-18", "2026-10-16")).isInstanceOf(PeriodoDosIndicadores.PeriodoInvalido.class);
	}

	@Test
	void ca15_1_constantes_iguais_as_do_python() {
		assertThat(PeriodoDosIndicadores.PERIODO_MAX_DIAS).isEqualTo(90);
		assertThat(PeriodoDosIndicadores.PERIODO_PADRAO_DIAS).isEqualTo(7);
		assertThat(PeriodoDosIndicadores.HORIZONTE_RESPOSTA_DIAS).isEqualTo(30);
	}

	// CA15.2
	@ParameterizedTest
	@CsvSource({"2026-10-16,2026-10-16,2026-10-15,2026-10-15", "2026-03-01,2026-03-31,2026-01-29,2026-02-28",
			"2026-07-19,2026-10-16,2026-04-20,2026-07-18", "2026-12-29,2027-01-04,2026-12-22,2026-12-28"})
	void ca15_2_anterior_tem_o_mesmo_tamanho_e_termina_na_vespera(String desde, String ate, String antDesde, String antAte) {
		var ant = PeriodoDosIndicadores.anterior(p(desde, ate));
		assertThat(ant.desde()).isEqualTo(LocalDate.parse(antDesde));
		assertThat(ant.ate()).isEqualTo(LocalDate.parse(antAte));
	}

	// CA15.11 (viradas de mes, ano e bissexto)
	@Test
	void ca15_11_virada_do_ano_e_ano_bissexto() {
		assertThat(p("2026-12-29", "2027-01-04").dias()).isEqualTo(7);
		assertThat(p("2028-02-28", "2028-03-01").dias()).isEqualTo(3);
		assertThat(p("2026-02-28", "2026-03-01").dias()).isEqualTo(2);
	}

	@Test
	void ca15_1_limites_sao_texto_iso_inicio_inclusivo_e_dia_seguinte_exclusivo() {
		var l = PeriodoDosIndicadores.limites(p("2026-10-12", "2026-10-14"));
		assertThat(l.inicio()).isEqualTo("2026-10-12T00:00:00");
		assertThat(l.fim()).isEqualTo("2026-10-15T00:00:00");
		var virada = PeriodoDosIndicadores.limites(p("2026-12-31", "2026-12-31"));
		assertThat(virada.fim()).isEqualTo("2027-01-01T00:00:00");
	}

	// D10: 500 onde o Python estoura
	@Test
	void ca15_1_extremos_baixos_estouram_no_padrao_e_no_anterior() {
		// padrao: ate antes de 0001-01-07 => ate - 6 dias sai de date (o Python da OverflowError)
		assertThatThrownBy(() -> p(null, "0001-01-03")).isInstanceOf(ErroInternoDoPython.class);
		assertThat(p(null, "0001-01-07").desde()).isEqualTo(LocalDate.of(1, 1, 1));
		// o anterior de 0001-01-01..0001-01-01 comecaria antes do ano 1
		var unico = p("0001-01-01", "0001-01-01");
		assertThatThrownBy(() -> PeriodoDosIndicadores.anterior(unico)).isInstanceOf(ErroInternoDoPython.class);
	}

	@Test
	void ca15_1_extremos_altos_ate_mais_30_dias_e_so_saude() {
		var ok = p("9999-11-30", "9999-11-30");
		PeriodoDosIndicadores.conferirExtremos(ok, false);
		var estoura = p("9999-12-31", "9999-12-31");
		assertThatThrownBy(() -> PeriodoDosIndicadores.conferirExtremos(estoura, false)).isInstanceOf(ErroInternoDoPython.class);
		assertThatThrownBy(() -> PeriodoDosIndicadores.conferirExtremos(p("9999-12-01", "9999-12-01"), false))
				.isInstanceOf(ErroInternoDoPython.class);
		// so_saude: so o limite do SQL (ate + 1 dia) conta: 9999-12-30 passa e 9999-12-31 estoura
		PeriodoDosIndicadores.conferirExtremos(p("9999-12-01", "9999-12-30"), true);
		assertThatThrownBy(() -> PeriodoDosIndicadores.conferirExtremos(p("9999-12-01", "9999-12-31"), true))
				.isInstanceOf(ErroInternoDoPython.class);
	}
}
