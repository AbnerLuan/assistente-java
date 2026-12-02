package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

/** QA da AG8 (CAG8.2, ataques de unidade): período vazio, invertido, dia inteiro bloqueado, ocupação fora do expediente, virada de horário de verão e período grande. */
class QaOcupacaoDoRecursoTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
	private static final ZoneId NY = ZoneId.of("America/New_York");
	private static final String SEMANA = "{\"seg\":[[\"09:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"qui\":[[\"09:00\",\"18:00\"]],\"sex\":[[\"09:00\",\"18:00\"]]}";

	private static Instant h(String local, ZoneId fuso) {
		return LocalDateTime.parse(local).atZone(fuso).toInstant();
	}

	@Test
	void qa_ag8_periodo_invertido_nao_tem_expediente_nem_estoura() {
		var r = OcupacaoDoRecurso.calcular(Expediente.de(SEMANA, SP), LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 8), List.of(), List.of());

		assertThat(r.minutosDeExpediente()).isZero();
		assertThat(r.percentual()).isNull();
	}

	@Test
	void qa_ag8_bloqueio_do_dia_inteiro_zera_o_expediente_e_o_percentual_e_nulo_sem_dividir_por_zero() {
		var bloqueio = new Intervalo(h("2026-12-14T00:00", SP), h("2026-12-15T00:00", SP));

		var r = OcupacaoDoRecurso.calcular(Expediente.de(SEMANA, SP), LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 14), List.of(bloqueio),
				List.of(new Intervalo(h("2026-12-14T10:00", SP), h("2026-12-14T11:00", SP))));

		assertThat(r.minutosDeExpediente()).isZero();
		assertThat(r.minutosOcupados()).isEqualTo(60);
		assertThat(r.percentual()).isNull();
	}

	@Test
	void qa_ag8_expediente_sem_faixa_nenhuma_ou_vazio_da_zero() {
		for (String json : new String[]{"{}", null, ""}) {
			var r = OcupacaoDoRecurso.calcular(Expediente.de(json, SP), LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 18), List.of(), List.of());

			assertThat(r.minutosDeExpediente()).as(String.valueOf(json)).isZero();
		}
	}

	@Test
	void qa_ag8_ocupacao_inteira_fora_do_periodo_nao_conta_() {
		var fora = new Intervalo(h("2026-12-10T10:00", SP), h("2026-12-10T11:00", SP));

		var r = OcupacaoDoRecurso.calcular(Expediente.de(SEMANA, SP), LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 14), List.of(), List.of(fora));

		assertThat(r.minutosOcupados()).isZero();
		assertThat(r.minutosDeExpediente()).isEqualTo(540);
		assertThat(r.percentual()).isEqualTo(0.0);
	}

	@Test
	void qa_ag8_dia_de_virada_do_horario_de_verao_mede_o_expediente_em_minutos_de_relogio_e_nao_em_24h() {
		// 08/03/2026 em Nova York perde uma hora (02:00 -> 03:00); o expediente é das 09:00 às 18:00 em dia útil, e 09/03 é segunda
		var r = OcupacaoDoRecurso.calcular(Expediente.de(SEMANA, NY), LocalDate.of(2026, 3, 9), LocalDate.of(2026, 3, 9), List.of(),
				List.of(new Intervalo(h("2026-03-09T09:00", NY), h("2026-03-09T10:00", NY))));

		assertThat(r.minutosDeExpediente()).isEqualTo(540);
		assertThat(r.minutosOcupados()).isEqualTo(60);
		// o período que atravessa o domingo da virada não perde nem ganha minuto de expediente
		var semana = OcupacaoDoRecurso.calcular(Expediente.de(SEMANA, NY), LocalDate.of(2026, 3, 6), LocalDate.of(2026, 3, 13), List.of(), List.of());
		assertThat(semana.minutosDeExpediente()).isEqualTo(6 * 540);
	}

	@Test
	void qa_ag8_ocupacao_que_cruza_o_horario_de_verao_e_cortada_ao_dia_local() {
		// o dia 08/03 em Nova York tem 23 h: a ocupação do dia todo é cortada em 1380 min
		var dia = new Intervalo(h("2026-03-07T12:00", NY), h("2026-03-09T12:00", NY));

		var r = OcupacaoDoRecurso.calcular(Expediente.de(SEMANA, NY), LocalDate.of(2026, 3, 8), LocalDate.of(2026, 3, 8), List.of(), List.of(dia));

		assertThat(r.minutosOcupados()).isEqualTo(23 * 60);
	}

	@Test
	void qa_ag8_periodo_de_90_dias_com_muitas_ocupacoes_calcula_sem_estourar() {
		var ocupacoes = new java.util.ArrayList<Intervalo>();
		for (int i = 0; i < 3000; i++) {
			Instant ini = h("2026-09-15T09:00", SP).plusSeconds(i * 1800L);
			ocupacoes.add(new Intervalo(ini, ini.plusSeconds(1800)));
		}

		var r = OcupacaoDoRecurso.calcular(Expediente.de(SEMANA, SP), LocalDate.of(2026, 9, 15), LocalDate.of(2026, 12, 13), List.of(), ocupacoes);

		assertThat(r.minutosDeExpediente()).isPositive();
		assertThat(r.minutosOcupados()).isEqualTo(3000 * 30);
	}
}
