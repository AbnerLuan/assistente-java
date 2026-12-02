package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CAG3.12 (spec AG3, DAG3.12): bloquear "dia inteiro" de uma data até outra (a prévia conta os compromissos do período antes de gravar, e eles ficam), "intervalo" numa data, remover, e os 422
 * junto do campo (fim antes do início, período acima de 60 dias).
 */
class BloqueiosRotasTest extends BaseDoCalendario {

	private static String corpoDeFerias(String recurso, String de, String ate) {
		return "{\"recurso_id\":" + recurso + ",\"dia_inteiro\":true,\"de\":\"" + de + "\",\"ate\":\"" + ate + "\",\"motivo\":\"Férias\"}";
	}

	private static String loc(JsonNode resposta) {
		return resposta.get("detail").get(0).get("loc").toString();
	}

	@Test
	void cag3_12_dia_inteiro_de_22_12_a_02_01_conta_os_tres_compromissos_antes_de_gravar_e_eles_ficam() {
		marcar("2026-12-22T10:00", "Ana Um");
		marcar("2026-12-28T10:00", "Bia Dois");
		marcar("2027-01-02T10:00", "Cris Tres");
		marcar("2026-12-21T10:00", "Fora do periodo");
		var previa = post(recepcao, "/bloqueios/previa", corpoDeFerias(String.valueOf(carla), "2026-12-22", "2027-01-02"));
		assertThat(status(previa)).as(texto(previa)).isEqualTo(200);
		assertThat(corpo(previa).get("compromissos")).hasSize(3);
		assertThat(corpo(previa).get("compromissos").get(0).get("acoes")).as("o mesmo CompromissoOut da lista").isNotNull();
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM agenda_bloqueio WHERE tenant_id = 2"))).as("a prévia não grava").isZero();

		var gravado = post(recepcao, "/bloqueios", corpoDeFerias(String.valueOf(carla), "2026-12-22", "2027-01-02"));
		assertThat(status(gravado)).as(texto(gravado)).isEqualTo(201);
		var b = corpo(gravado);
		assertThat(b.get("recurso_id").asLong()).isEqualTo(carla);
		assertThat(b.get("inicio").asString()).isEqualTo("2026-12-22T00:00:00-03:00");
		assertThat(b.get("fim").asString()).as("até o fim do último dia").isEqualTo("2027-01-03T00:00:00-03:00");
		assertThat(b.get("motivo").asString()).isEqualTo("Férias");
		assertThat(b.get("origem").asString()).isEqualTo("painel");

		var lista = corpo(get(soVer, "/bloqueios?de=2026-12-22&ate=2027-01-02"));
		assertThat(lista).hasSize(1);
		assertThat(lista.get(0).get("id").asLong()).isEqualTo(b.get("id").asLong());
		assertThat(corpo(get(soVer, "/bloqueios?de=2026-12-01&ate=2026-12-10"))).as("fora do período").isEmpty();
		assertThat(corpo(get(soVer, "/compromissos?de=2026-12-22&ate=2027-01-02"))).as("os três continuam marcados").hasSize(3);

		// marcar dentro do bloqueio é aviso (a equipe pode, DA10), não recusa
		var avisos = post(recepcao, "/compromissos/previa", corpoDeMarcar(limpeza, "2026-12-23T10:00", "Dani"));
		assertThat(corpo(avisos).get("avisos").toString()).contains("em_bloqueio");

		var removido = pedirFora("DELETE", B + "/bloqueios/" + b.get("id").asLong(), recepcao, null);
		assertThat(status(removido)).isEqualTo(204);
		assertThat(corpo(get(soVer, "/bloqueios?de=2026-12-22&ate=2027-01-02"))).isEmpty();
		assertThat(status(pedirFora("DELETE", B + "/bloqueios/" + b.get("id").asLong(), recepcao, null))).isEqualTo(404);
	}

	@Test
	void cag3_12_intervalo_de_uma_data_grava_no_fuso_da_agenda_e_a_agenda_toda_conta_todos_os_recursos() {
		marcar("2026-10-16T10:30", "Ana Um");
		var corpo = "{\"recurso_id\":null,\"dia_inteiro\":false,\"de\":\"2026-10-16\",\"inicio\":\"10:00\",\"fim\":\"12:00\",\"motivo\":\"\"}";
		var previa = post(recepcao, "/bloqueios/previa", corpo);
		assertThat(corpo(previa).get("compromissos")).hasSize(1);
		var gravado = post(recepcao, "/bloqueios", corpo);
		assertThat(status(gravado)).as(texto(gravado)).isEqualTo(201);
		assertThat(corpo(gravado).get("recurso_id").isNull()).isTrue();
		assertThat(corpo(gravado).get("inicio").asString()).isEqualTo("2026-10-16T10:00:00-03:00");
		assertThat(corpo(gravado).get("fim").asString()).isEqualTo("2026-10-16T12:00:00-03:00");
		assertThat(corpo(gravado).get("motivo").isNull()).as("sem motivo").isTrue();
	}

	@Test
	void cag3_12_fim_antes_do_inicio_periodo_acima_de_60_dias_e_recurso_de_fora_sao_422_junto_do_campo() {
		var fimAntes = post(recepcao, "/bloqueios",
				"{\"recurso_id\":null,\"dia_inteiro\":false,\"de\":\"2026-10-16\",\"inicio\":\"12:00\",\"fim\":\"10:00\",\"motivo\":\"\"}");
		assertThat(status(fimAntes)).isEqualTo(422);
		assertThat(loc(corpo(fimAntes))).isEqualTo("[\"body\",\"fim\"]");
		var acima = post(recepcao, "/bloqueios", corpoDeFerias("null", "2026-12-01", "2027-02-05"));
		assertThat(status(acima)).as("67 dias").isEqualTo(422);
		assertThat(loc(corpo(acima))).isEqualTo("[\"body\",\"ate\"]");
		assertThat(status(post(recepcao, "/bloqueios", corpoDeFerias("null", "2026-12-01", "2027-01-29")))).as("60 dias").isEqualTo(201);
		var invertido = post(recepcao, "/bloqueios", corpoDeFerias("null", "2026-12-10", "2026-12-01"));
		assertThat(loc(corpo(invertido))).isEqualTo("[\"body\",\"ate\"]");
		var semAte = post(recepcao, "/bloqueios", "{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2026-12-10\",\"motivo\":\"\"}");
		assertThat(loc(corpo(semAte))).isEqualTo("[\"body\",\"ate\"]");
		var horaRuim = post(recepcao, "/bloqueios",
				"{\"recurso_id\":null,\"dia_inteiro\":false,\"de\":\"2026-10-16\",\"inicio\":\"25:00\",\"fim\":\"26:00\",\"motivo\":\"\"}");
		assertThat(status(horaRuim)).isEqualTo(422);
		var recursoDeFora = post(recepcao, "/bloqueios", corpoDeFerias("999999", "2026-12-01", "2026-12-02"));
		assertThat(status(recursoDeFora)).isEqualTo(422);
		assertThat(loc(corpo(recursoDeFora))).isEqualTo("[\"body\",\"recurso_id\"]");
		var motivoLongo = post(recepcao, "/bloqueios",
				"{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2026-12-01\",\"ate\":\"2026-12-01\",\"motivo\":\"" + "m".repeat(81) + "\"}");
		assertThat(loc(corpo(motivoLongo))).isEqualTo("[\"body\",\"motivo\"]");
	}

	@Test
	void cag3_12_a_leitura_aceita_ate_31_dias_e_recusa_o_resto_com_422_na_query() {
		assertThat(status(get(soVer, "/bloqueios?de=2026-10-01&ate=2026-11-01"))).as("31 dias de diferença").isEqualTo(200);
		var longo = get(soVer, "/bloqueios?de=2026-10-01&ate=2026-11-02");
		assertThat(status(longo)).isEqualTo(422);
		assertThat(loc(corpo(longo))).isEqualTo("[\"query\",\"ate\"]");
		assertThat(status(get(soVer, "/compromissos?de=2026-10-01&ate=2026-11-02"))).isEqualTo(422);
		assertThat(status(get(soVer, "/compromissos?de=2026-10-05&ate=2026-10-01"))).isEqualTo(422);
		assertThat(status(get(soVer, "/compromissos?ate=2026-10-01"))).as("falta o de").isEqualTo(422);
		assertThat(status(get(soVer, "/compromissos?de=ontem&ate=2026-10-01"))).isEqualTo(422);
	}
}
