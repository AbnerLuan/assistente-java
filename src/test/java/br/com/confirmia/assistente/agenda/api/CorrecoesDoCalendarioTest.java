package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Correções da revisão da AG3: as sugestões do motor para a equipe só oferecem com quem foi escolhido e, ao mover, não contam o próprio compromisso (DAG3.6); o recurso desativado que ainda tem
 * compromisso segue na lista da grade, marcado inativo.
 */
class CorrecoesDoCalendarioTest extends BaseDoCalendario {

	private static final String DIA = "2026-10-16";

	private List<String> horas(String query) {
		var r = get(recepcao, "/horarios?servico_id=" + limpeza + "&data=" + DIA + query);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var l = new ArrayList<String>();
		corpo(r).forEach(h -> l.add(h.get("hora_local").asString()));
		return l;
	}

	private long novoProfissional(String nome) {
		var r = post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"" + nome + "\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("id").asLong();
	}

	@Test
	void sugestoes_com_pessoa_escolhida_so_oferecem_com_ela() {
		long bia = novoProfissional("Bia");
		marcar(DIA + "T10:00", "Ana Teste");
		var qualquer = horas("");
		assertThat(qualquer).as("sem escolha, a Bia atende no horário da Carla").contains("10:00");
		assertThat(horas("&recurso_id=" + carla)).as("com a Carla escolhida, o horário dela ocupado não é oferecido").doesNotContain("10:00");
		assertThat(horas("&recurso_id=" + bia)).as("a Bia está livre").contains("10:00");
		var comRecurso = get(recepcao, "/horarios?servico_id=" + limpeza + "&data=" + DIA + "&recurso_id=" + carla);
		corpo(comRecurso).forEach(h -> assertThat(h.get("recursos").get(0).get("id").asLong()).isEqualTo(carla));
	}

	@Test
	void ao_mover_o_proprio_compromisso_nao_conta_como_ocupado_nas_sugestoes() {
		long id = marcar(DIA + "T10:00", "Ana Teste").get("id").asLong();
		assertThat(horas("&recurso_id=" + carla)).doesNotContain("10:00");
		assertThat(horas("&recurso_id=" + carla + "&compromisso_id=" + id)).as("o horário do próprio compromisso volta").contains("10:00");
		assertThat(status(get(recepcao, "/horarios?servico_id=" + limpeza + "&data=" + DIA + "&compromisso_id=abc"))).isEqualTo(422);
	}

	@Test
	void recurso_desativado_com_compromisso_segue_na_lista_marcado_inativo_e_sem_compromisso_some() {
		novoProfissional("Bia");
		marcar(DIA + "T10:00", "Ana Teste");
		var sala = post(responsavel, "/recursos", "{\"tipo\":\"sala\",\"nome\":\"Sala 1\"}");
		long salaId = corpo(sala).get("id").asLong();
		assertThat(status(pedirFora("PUT", B + "/recursos/" + salaId, responsavel, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(status(pedirFora("PUT", B + "/recursos/" + carla, responsavel, "{\"ativo\":false}"))).isEqualTo(200);

		JsonNode recursos = corpo(get(soVer, "")).get("recursos");
		JsonNode daCarla = null;
		for (JsonNode r : recursos) {
			assertThat(r.get("id").asLong()).as("a sala desativada sem compromisso não entra").isNotEqualTo(salaId);
			if (r.get("id").asLong() == carla) {
				daCarla = r;
			}
		}
		assertThat(daCarla).as("a Carla, desativada, ainda tem compromisso").isNotNull();
		assertThat(daCarla.get("ativo").asBoolean()).isFalse();
		for (JsonNode r : recursos) {
			if (r.get("id").asLong() != carla) {
				assertThat(r.get("ativo").asBoolean()).isTrue();
			}
		}
	}
}
