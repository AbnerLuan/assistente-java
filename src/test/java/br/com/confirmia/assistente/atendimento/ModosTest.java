package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import tools.jackson.databind.JsonNode;

/**
 * CA12.11 (unidade): modos.py. {@code responder_em} (agrupamento 8 s, carência 120 s, o max do humano_primeiro, o horário do
 * so_fora_do_horario pelo Clock) e {@code motivo_da_resposta} (o primeiro motivo da lista, para cada uma das 160 combinações).
 */
@Timeout(120)
class ModosTest extends BaseDoAtendimento {

	private static final String MOMENTO = "2026-10-16T14:30:00";

	private Object responderEm(String modo, int agrupamento, int carencia, String atual, String horarioJson) {
		config(numA, "modo", modo, "agrupamento_s", agrupamento, "carencia_s", carencia, "horario_json", horarioJson, "fuso",
				"America/Sao_Paulo");
		Long c = conversaId(numA, CLI);
		if (c == null) {
			c = semearConversa(numA, CLI, "Maria", "ia");
		}
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(atual, c).update();
		return modos.responderEm(configs.config(numA), linhaDeEstado(c), MOMENTO);
	}

	// port: test_spec06_ia_respondendo.py::test_modos_responder_em_unidade (e o oráculo de 210 combinações)
	@Test
	void ca12_11_responder_em_igual_ao_python_para_cada_modo_agrupamento_carencia_e_responder_em_atual() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("responder_em")) {
			String atual = l.get(3).isNull() ? null : l.get(3).asString();
			Object obtido = responderEm(l.get(0).asString(), l.get(1).asInt(), l.get(2).asInt(), atual, l.get(4).asString());
			Object esperado = l.get(6).isNull() ? null : l.get(6).asString();
			if (!java.util.Objects.equals(esperado, obtido)) {
				falhas.add(l.toString() + " veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}

	@Test
	void ca12_11_tabela_com_agrupamento_8_e_carencia_120() {
		assertThat(responderEm("desligado", 8, 120, null, "{}")).isNull();
		assertThat(responderEm("sombra", 8, 120, null, "{}")).isEqualTo("2026-10-16T14:30:08");
		assertThat(responderEm("ia_primeiro", 8, 120, null, "{}")).isEqualTo("2026-10-16T14:30:08");
		assertThat(responderEm("humano_primeiro", 8, 120, null, "{}")).isEqualTo("2026-10-16T14:32:00");
		// as seguintes dão max(responder_em, agora + 8), sem renovar a carência
		assertThat(responderEm("humano_primeiro", 8, 120, "2026-10-16T14:32:00", "{}")).isEqualTo("2026-10-16T14:32:00");
		assertThat(responderEm("humano_primeiro", 8, 120, "2026-10-16T14:30:03", "{}")).isEqualTo("2026-10-16T14:30:08");
		// carência menor que o agrupamento: vale o agrupamento
		assertThat(responderEm("humano_primeiro", 8, 3, null, "{}")).isEqualTo("2026-10-16T14:30:08");
	}

	@Test
	void ca12_11_so_fora_do_horario_nada_dentro_e_agora_mais_8_fora_pelo_clock() {
		String h = "{\"sex\":[[\"08:00\",\"18:00\"]]}";
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30, 0)); // sexta, dentro
		assertThat(responderEm("so_fora_do_horario", 8, 120, null, h)).isNull();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 18, 0, 0)); // fim exclusivo: fora
		assertThat(responderEm("so_fora_do_horario", 8, 120, null, h)).isEqualTo("2026-10-16T14:30:08");
		relogio.definir(LocalDateTime.of(2026, 10, 17, 10, 0, 0)); // sábado
		assertThat(responderEm("so_fora_do_horario", 8, 120, null, h)).isEqualTo("2026-10-16T14:30:08");
		assertThat(responderEm("so_fora_do_horario", 8, 120, null, "{}")).as("horário vazio = sempre fora")
				.isEqualTo("2026-10-16T14:30:08");
	}

	@Test
	void ca12_11_real_so_para_os_tres_modos_com_ia() {
		assertThat(modos.real("ia_primeiro")).isTrue();
		assertThat(modos.real("humano_primeiro")).isTrue();
		assertThat(modos.real("so_fora_do_horario")).isTrue();
		assertThat(modos.real("sombra")).isFalse();
		assertThat(modos.real("desligado")).isFalse();
		assertThat(modos.real("")).isFalse();
		assertThat(modos.real("IA_PRIMEIRO")).isFalse();
	}

	// port: test_spec38_resumo.py (motivo_da_resposta) e o oráculo de 160 combinações
	@Test
	void ca12_11_motivo_da_resposta_o_primeiro_motivo_da_lista_para_cada_combinacao() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("motivo_da_resposta")) {
			// um número com papel comandos de cada vez (índice único): zera o outro
			config(numA, "modo", l.get(0).asString(), "papel", l.get(1).asString());
			String obtido = modos.motivoDaResposta(configs.config(numA), l.get(2).asBoolean(), l.get(3).asBoolean(),
					l.get(4).asBoolean(), l.get(5).asBoolean());
			if (!l.get(6).asString().equals(obtido)) {
				falhas.add(l + " veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}
}
