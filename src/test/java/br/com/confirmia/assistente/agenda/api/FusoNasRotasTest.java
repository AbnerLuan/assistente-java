package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/**
 * CAG3.8 (spec AG3, DAG3.3): o fuso na borda, pelo servidor. Agenda em {@code America/Manaus} (e o processo em {@code America/Sao_Paulo}): a entrada local vira o instante certo, a saída traz o
 * deslocamento do fuso da agenda com {@code data_local} e {@code hora_local}, "hoje" é o de Manaus, e a hora que não existe (ou é ambígua) no fuso é 422 em {@code body.inicio}.
 */
class FusoNasRotasTest extends BaseDoCalendario {

	private void trocarFuso(String fuso) {
		var r = pedirFora("PUT", B + "/configuracao", responsavel, "{\"fuso\":\"" + fuso + "\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	@Test
	void cag3_8_marcar_as_08_00_de_manaus_grava_12_00_z_e_sai_com_o_deslocamento_do_fuso_da_agenda() {
		trocarFuso("America/Manaus");
		var r = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, "2026-10-16T08:00", "Ana Teste"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var c = corpo(r);
		assertThat(c.get("inicio").asString()).isEqualTo("2026-10-16T08:00:00-04:00");
		assertThat(c.get("fim").asString()).isEqualTo("2026-10-16T09:00:00-04:00");
		assertThat(c.get("data_local").asString()).isEqualTo("2026-10-16");
		assertThat(c.get("hora_local").asString()).isEqualTo("08:00");
		assertThat(c.get("hora_fim_local").asString()).isEqualTo("09:00");
		assertThat(comoSuperusuario(
				"SELECT to_char(inicio AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI') FROM agenda_compromisso WHERE id = " + c.get("id").asLong()))
				.isEqualTo("2026-10-16T12:00");
		// a Lista e o cartão da conversa leem o mesmo
		var lista = corpo(get(soVer, "/compromissos?de=2026-10-16&ate=2026-10-16"));
		assertThat(lista).hasSize(1);
		assertThat(lista.get(0).get("hora_local").asString()).isEqualTo("08:00");
		// o expediente é de Manaus: 08:00 é antes das 09:00, e a prévia avisa
		var previa = post(recepcao, "/compromissos/previa", corpoDeMarcar(limpeza, "2026-10-17T08:00", "Bia Teste"));
		assertThat(corpo(previa).get("avisos").toString()).contains("fora_do_expediente");
		assertThat(corpo(previa).get("fim").asString()).isEqualTo("2026-10-17T09:00:00-04:00");
	}

	@Test
	void cag3_8_o_hoje_da_agenda_e_o_dia_de_manaus_na_virada_do_dia() {
		trocarFuso("America/Manaus");
		// 00:30 em São Paulo do dia 16 ainda é 23:30 do dia 15 em Manaus
		irPara(LocalDateTime.of(2026, 10, 16, 0, 30));
		assertThat(corpo(get(soVer, "")).get("hoje").asString()).isEqualTo("2026-10-15");
		assertThat(corpo(get(soVer, "/hoje")).get("data").asString()).isEqualTo("2026-10-15");
		trocarFuso("America/Sao_Paulo");
		assertThat(corpo(get(soVer, "")).get("hoje").asString()).isEqualTo("2026-10-16");
	}

	@Test
	void cag3_8_hora_inexistente_ou_ambigua_no_fuso_da_agenda_e_422_em_body_inicio() {
		trocarFuso("America/New_York");
		var inexistente = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, "2027-03-14T02:30", "Ana Teste"));
		assertThat(status(inexistente)).isEqualTo(422);
		assertThat(corpo(inexistente).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"inicio\"]");
		var ambigua = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, "2026-11-01T01:30", "Ana Teste"));
		assertThat(status(ambigua)).isEqualTo(422);
		assertThat(corpo(ambigua).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"inicio\"]");
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 2"))).isZero();
		var semT = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, "2026-11-02 10:00", "Ana Teste"));
		assertThat(status(semT)).as("formato fora de AAAA-MM-DDTHH:MM").isEqualTo(422);
	}
}
