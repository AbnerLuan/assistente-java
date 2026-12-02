package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Periodo;

/** CAG6.1 (a parte pura): a preferência da entrada combina dia da semana e período do dia no fuso da agenda; vazia serve qualquer horário. */
class PreferenciaDaEsperaTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

	/** Quinta 15/10/2026 (dia da semana: quinta) às {@code hora}:00 em São Paulo. */
	private static Instant quinta(int hora) {
		return LocalDateTime.of(2026, 10, 15, hora, 0).atZone(SP).toInstant();
	}

	private static Instant terca(int hora) {
		return LocalDateTime.of(2026, 10, 13, hora, 0).atZone(SP).toInstant();
	}

	@Test
	void vazia_serve_qualquer_dia_e_periodo() {
		var vazia = PreferenciaDaEspera.vazia();
		assertThat(vazia.semPreferencia()).isTrue();
		assertThat(vazia.combina(quinta(8), SP)).isTrue();
		assertThat(vazia.combina(terca(20), SP)).isTrue();
	}

	@Test
	void so_tercas_nao_serve_a_quinta_e_serve_a_terca() {
		var soTercas = new PreferenciaDaEspera(Set.of(DayOfWeek.TUESDAY), Set.of());
		assertThat(soTercas.combina(terca(15), SP)).isTrue();
		assertThat(soTercas.combina(quinta(15), SP)).isFalse();
	}

	@Test
	void quintas_a_tarde_serve_quinta_15h_e_nao_quinta_10h() {
		var quintaTarde = new PreferenciaDaEspera(Set.of(DayOfWeek.THURSDAY), Set.of(Periodo.TARDE));
		assertThat(quintaTarde.combina(quinta(15), SP)).isTrue();
		assertThat(quintaTarde.combina(quinta(10), SP)).isFalse();
		assertThat(quintaTarde.combina(terca(15), SP)).isFalse();
	}

	@Test
	void periodos_em_mais_de_um_valem_se_qualquer_um_contem_a_hora() {
		var p = new PreferenciaDaEspera(Set.of(), Set.of(Periodo.MANHA, Periodo.NOITE));
		assertThat(p.combina(quinta(9), SP)).isTrue();
		assertThat(p.combina(quinta(19), SP)).isTrue();
		assertThat(p.combina(quinta(14), SP)).isFalse();
	}

	@Test
	void o_dia_e_a_hora_sao_os_do_fuso_da_agenda_nao_os_de_utc() {
		// 23:30 de quinta em São Paulo já é sexta em UTC
		Instant quintaTarde = LocalDateTime.of(2026, 10, 15, 23, 30).atZone(SP).toInstant();
		var soQuinta = new PreferenciaDaEspera(Set.of(DayOfWeek.THURSDAY), Set.of(Periodo.NOITE));
		assertThat(soQuinta.combina(quintaTarde, SP)).isTrue();
		assertThat(soQuinta.combina(quintaTarde, ZoneId.of("UTC"))).isFalse();
	}

	@Test
	void a_descricao_diz_o_que_a_pessoa_pediu() {
		assertThat(PreferenciaDaEspera.vazia().descricao()).isEmpty();
		assertThat(new PreferenciaDaEspera(Set.of(DayOfWeek.THURSDAY), Set.of(Periodo.TARDE)).descricao()).isEqualTo("às quintas, à tarde");
		assertThat(new PreferenciaDaEspera(Set.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), Set.of()).descricao()).isEqualTo("às segundas e quartas");
		assertThat(new PreferenciaDaEspera(Set.of(DayOfWeek.SATURDAY), Set.of(Periodo.MANHA)).descricao()).isEqualTo("em sábados, de manhã");
		assertThat(new PreferenciaDaEspera(Set.of(), Set.of(Periodo.MANHA, Periodo.NOITE)).descricao()).isEqualTo("de manhã ou à noite");
	}
}
