package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

/** CAG8.2 (unidade): minutos de expediente (faixas, feriado, bloqueios) e minutos ocupados (corte ao período, encaixe incluído) de um recurso. */
class OcupacaoDoRecursoTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
	private static final String SEMANA = "{\"seg\":[[\"09:00\",\"12:00\"],[\"13:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"feriados\":[\"2026-12-22\"]}";
	private static final LocalDate SEGUNDA = LocalDate.of(2026, 12, 21);

	private static Instant h(String local) {
		return LocalDateTime.parse(local).atZone(SP).toInstant();
	}

	private static Intervalo de(String inicio, String fim) {
		return new Intervalo(h(inicio), h(fim));
	}

	@Test
	void expediente_soma_as_faixas_dos_dias_e_o_feriado_zera_o_dia() {
		var expediente = Expediente.de(SEMANA, SP);

		// segunda: 3 h + 5 h = 480 min; terça é feriado
		var r = OcupacaoDoRecurso.calcular(expediente, SEGUNDA, SEGUNDA.plusDays(1), List.of(), List.of());

		assertThat(r.minutosDeExpediente()).isEqualTo(480);
		assertThat(r.minutosOcupados()).isZero();
		assertThat(r.percentual()).isEqualTo(0.0);
	}

	@Test
	void bloqueios_tiram_do_expediente_so_o_que_cai_nas_faixas_e_os_que_se_sobrepoem_contam_uma_vez() {
		var expediente = Expediente.de(SEMANA, SP);
		var bloqueios = List.of(de("2026-12-21T11:00", "2026-12-21T13:30"), de("2026-12-21T12:30", "2026-12-21T14:00"),
				de("2026-12-21T07:00", "2026-12-21T09:30"));

		var r = OcupacaoDoRecurso.calcular(expediente, SEGUNDA, SEGUNDA, bloqueios, List.of());

		// 480 - (11:00-12:00 = 60) - (13:00-14:00 = 60) - (09:00-09:30 = 30); 12:00-13:00 está fora das faixas
		assertThat(r.minutosDeExpediente()).isEqualTo(330);
	}

	@Test
	void ocupacoes_sao_cortadas_ao_periodo_e_o_encaixe_conta_pelo_proprio_tamanho() {
		var expediente = Expediente.de(SEMANA, SP);
		var ocupacoes = List.of(de("2026-12-20T23:30", "2026-12-21T00:30"), de("2026-12-21T10:00", "2026-12-21T10:30"),
				de("2026-12-21T10:00", "2026-12-21T10:20"),
				de("2026-12-21T23:30", "2026-12-22T00:30"));

		var r = OcupacaoDoRecurso.calcular(expediente, SEGUNDA, SEGUNDA, List.of(), ocupacoes);

		// 30 (corte do começo) + 30 + 20 (encaixe) + 30 (corte do fim)
		assertThat(r.minutosOcupados()).isEqualTo(110);
		assertThat(r.percentual()).isEqualTo(22.9);
	}

	@Test
	void sem_expediente_no_periodo_nao_ha_percentual() {
		var expediente = Expediente.de(SEMANA, SP);

		var r = OcupacaoDoRecurso.calcular(expediente, LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 27), List.of(),
				List.of(de("2026-12-26T10:00", "2026-12-26T11:00")));

		assertThat(r.minutosDeExpediente()).isZero();
		assertThat(r.minutosOcupados()).isEqualTo(60);
		assertThat(r.percentual()).isNull();
	}
}
