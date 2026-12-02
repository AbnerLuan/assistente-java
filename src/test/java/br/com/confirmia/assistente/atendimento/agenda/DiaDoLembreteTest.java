package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

/** QA da AG5, achado 4: o {dia} do lembrete, no fuso da agenda (sem Spring, sem banco). */
class DiaDoLembreteTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

	private static Instant em(ZoneId zona, int mes, int dia, int hora, int minuto) {
		return LocalDateTime.of(2026, mes, dia, hora, minuto).atZone(zona).toInstant();
	}

	@Test
	void qa_ag5_achado4_no_mesmo_dia_hoje_na_vespera_amanha_e_mais_adiante_a_semana() {
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 10, 16, 14, 0), em(SP, 10, 16, 12, 0), SP)).isEqualTo("hoje");
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 10, 16, 10, 0), em(SP, 10, 15, 10, 0), SP)).isEqualTo("amanhã, sexta, 16/10");
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 10, 17, 10, 0), em(SP, 10, 15, 10, 0), SP)).isEqualTo("sábado, 17/10");
	}

	@Test
	void qa_ag5_achado4_perto_da_meia_noite_a_data_e_a_do_fuso_e_nao_a_da_utc() {
		// 23:50 de quinta em São Paulo já é sexta na UTC; o compromisso é sexta 00:20 em São Paulo
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 10, 16, 0, 20), em(SP, 10, 15, 23, 50), SP)).as("envio 23:50 de quinta, compromisso 00:20 de sexta")
				.isEqualTo("amanhã, sexta, 16/10");
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 10, 15, 23, 59), em(SP, 10, 15, 0, 0), SP)).as("o mesmo dia local, 23:59").isEqualTo("hoje");
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 10, 16, 0, 0), em(SP, 10, 15, 23, 59), SP)).as("meia-noite em ponto do dia seguinte")
				.isEqualTo("amanhã, sexta, 16/10");
		var toquio = ZoneId.of("Asia/Tokyo");
		// agora: quinta 08:00 em Tóquio (quarta 23:00 UTC); início: quinta 23:50 em Tóquio (quinta 14:50 UTC)
		assertThat(TextosDaAgenda.diaDoLembrete(em(toquio, 10, 15, 23, 50), em(toquio, 10, 15, 8, 0), toquio)).isEqualTo("hoje");
		var honolulu = ZoneId.of("Pacific/Honolulu");
		assertThat(TextosDaAgenda.diaDoLembrete(em(honolulu, 10, 16, 0, 10), em(honolulu, 10, 15, 22, 0), honolulu)).isEqualTo("amanhã, sexta, 16/10");
	}

	@Test
	void qa_ag5_achado4_virada_de_mes_ano_e_horario_de_verao() {
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 11, 1, 9, 0), em(SP, 10, 31, 9, 0), SP)).isEqualTo("amanhã, domingo, 01/11");
		assertThat(TextosDaAgenda.diaDoLembrete(LocalDateTime.of(2027, 1, 1, 9, 0).atZone(SP).toInstant(),
				LocalDateTime.of(2026, 12, 31, 9, 0).atZone(SP).toInstant(), SP))
				.isEqualTo("amanhã, sexta, 01/01");
		var ny = ZoneId.of("America/New_York");
		// 7/11/2026 23:30 -> 8/11 00:30 (volta do horário de verão: o dia de 25 horas)
		assertThat(TextosDaAgenda.diaDoLembrete(em(ny, 11, 8, 0, 30), em(ny, 11, 7, 23, 30), ny)).isEqualTo("amanhã, domingo, 08/11");
	}

	@Test
	void qa_ag5_achado4_compromisso_antes_do_envio_vira_hoje_e_nunca_lanca() {
		assertThat(TextosDaAgenda.diaDoLembrete(em(SP, 10, 15, 9, 0), em(SP, 10, 16, 9, 0), SP)).isEqualTo("hoje");
		assertThat(TextosDaAgenda.diaDoLembrete(Instant.EPOCH, Instant.EPOCH, ZoneId.of("UTC"))).isEqualTo("hoje");
	}
}
