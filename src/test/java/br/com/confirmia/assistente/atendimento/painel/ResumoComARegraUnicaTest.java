package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CAU5.4.3 (spec U5 lote 2): {@code GET /numeros/resumo} traz o motivo e a frase da regra única, inclusive os motivos novos
 * (desconectado, sem_servicos, limite).
 */
class ResumoComARegraUnicaTest extends BaseDoPainelDoAtendimento {

	private JsonNode linha(long numeroId) {
		for (JsonNode l : get("/numeros/resumo").json()) {
			if (l.get("numero_id").asLong() == numeroId) {
				return l;
			}
		}
		return null;
	}

	@Test
	void cau5_4_3_motivo_e_frase_de_cada_situacao() {
		config(numA, "modo", "ia_primeiro", "horario_json", "{\"seg\":[[\"08:00\",\"12:00\"]]}");
		assertThat(linha(numA).get("motivo").asString()).isEqualTo("ia_primeiro");
		assertThat(linha(numA).get("frase").asString()).isEqualTo("Sim: IA primeiro");
		assertThat(linha(numA).get("ia_responde").asBoolean()).isTrue();

		jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(numA).update();
		assertThat(linha(numA).get("motivo").asString()).isEqualTo("desconectado");
		assertThat(linha(numA).get("frase").asString()).isEqualTo("Não: o número está desconectado");
		assertThat(linha(numA).get("ia_responde").asBoolean()).isFalse();

		jdbc.sql("UPDATE numero SET status = 'conectado' WHERE id = ?").param(numA).update();
		jdbc.sql("UPDATE atendimento_config SET ia_base = NULL WHERE numero_id = ?").param(numA).update();
		assertThat(linha(numA).get("motivo").asString()).isEqualTo("sem_servicos");

		config(numA, "ia_base", BASE_COM_SERVICOS, "max_respostas_hora", 0);
		assertThat(linha(numA).get("motivo").asString()).isEqualTo("limite_hora");

		config(numA, "max_respostas_hora", 30, "modo", "desligado");
		assertThat(linha(numA).get("motivo").asString()).isEqualTo("desligado");
		// o outro número não muda por causa deste
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("desligado");
	}
}
