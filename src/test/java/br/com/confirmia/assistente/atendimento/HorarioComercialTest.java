package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CA12.12: horário comercial pelo Clock (horario.py). Bordas, fusos, virada de dia, horário/fuso gravados inválidos (fora, com
 * WARNING, sem exceção) e todas as mensagens de validar_horario e validar_fuso (oráculo do Python).
 */
@Timeout(120)
class HorarioComercialTest extends BaseDoAtendimento {

	private static final String SEXTA = "{\"sex\":[[\"08:00\",\"12:00\"],[\"13:30\",\"18:00\"]],\"feriados\":[\"2026-12-25\"]}";

	private static List<String> strings(String chave) {
		var lista = new ArrayList<String>();
		OraculoDoPython.secao("dentro_invalido").get(chave).forEach(n -> lista.add(n.asString()));
		return lista;
	}

	private void gravar(String horarioJson, String fuso) {
		config(numA, "horario_json", horarioJson, "fuso", fuso);
	}

	/** O relógio parado no instante local (São Paulo) dado. */
	private boolean dentroEm(LocalDateTime saoPaulo) {
		relogio.definir(saoPaulo);
		return horario.dentroAgora(configs.config(numA));
	}

	// port: test_qa_spec05_horario.py::test_qa_bordas_ingenuo_e_com_fuso
	@Test
	void ca12_12_bordas_da_sexta_pelo_clock() {
		gravar(SEXTA, "America/Sao_Paulo");
		// 2026-10-16 é sexta
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 7, 59, 59))).as("07:59:59").isFalse();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 8, 0, 0))).as("08:00:00").isTrue();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 11, 59, 59))).as("11:59:59").isTrue();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 12, 0, 0))).as("12:00:00").isFalse();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 13, 29, 59))).as("13:29:59").isFalse();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 13, 30, 0))).as("13:30:00").isTrue();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 17, 59, 59))).as("17:59:59").isTrue();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 18, 0, 0))).as("18:00:00").isFalse();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 17, 9, 0, 0))).as("sábado, sem faixa").isFalse();
		assertThat(dentroEm(LocalDateTime.of(2026, 12, 25, 9, 0, 0))).as("25/12 é feriado (sexta)").isFalse();
		assertThat(dentroEm(LocalDateTime.of(2026, 12, 18, 9, 0, 0))).as("outra sexta de dezembro").isTrue();
	}

	@Test
	void ca12_12_horario_vazio_e_sempre_fora_em_todas_as_horas() {
		gravar("{}", "America/Sao_Paulo");
		for (int h = 0; h < 24; h++) {
			assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, h, 0, 0))).as("hora " + h).isFalse();
		}
	}

	@Test
	void ca12_12_o_mesmo_instante_em_toquio_cai_em_outro_dia() {
		// sexta 20:00 em São Paulo = sábado 08:00 em Tóquio
		var h = "{\"sex\":[[\"19:00\",\"21:00\"]],\"sab\":[[\"07:00\",\"09:00\"]]}";
		gravar(h, "America/Sao_Paulo");
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 20, 0, 0))).isTrue();
		gravar("{\"sex\":[[\"19:00\",\"21:00\"]]}", "Asia/Tokyo");
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 20, 0, 0))).as("em Tóquio já é sábado").isFalse();
		gravar("{\"sab\":[[\"07:00\",\"09:00\"]]}", "Asia/Tokyo");
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 20, 0, 0))).as("sábado 08:00 em Tóquio").isTrue();
	}

	@Test
	void ca12_12_virada_de_dia_o_feriado_vale_no_fuso_do_numero_nao_em_utc() {
		// 25/12 02:00 UTC ainda é 24/12 23:00 em São Paulo (quinta)
		gravar("{\"qui\":[[\"22:00\",\"23:59\"]],\"feriados\":[\"2026-12-25\"]}", "America/Sao_Paulo");
		assertThat(dentroEm(LocalDateTime.of(2026, 12, 24, 23, 0, 0))).isTrue();
		// 25/12 22:00 em São Paulo é feriado, mesmo com faixa na sexta
		gravar("{\"sex\":[[\"20:00\",\"23:00\"]],\"feriados\":[\"2026-12-25\"]}", "America/Sao_Paulo");
		assertThat(dentroEm(LocalDateTime.of(2026, 12, 25, 22, 0, 0))).isFalse();
	}

	@Test
	void ca12_12_o_relogio_anda_e_a_resposta_acompanha_dentro_do_mesmo_teste() {
		gravar(SEXTA, "America/Sao_Paulo");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 11, 59, 58));
		assertThat(horario.dentroAgora(configs.config(numA))).isTrue();
		relogio.avancar(Duration.ofSeconds(2));
		assertThat(horario.dentroAgora(configs.config(numA))).isFalse();
	}

	// port: test_qa_spec05_horario.py::test_qa_quando_em_outro_fuso_e_convertido (e o oráculo de 632 instantes UTC)
	@Test
	void ca12_12_dentro_do_horario_igual_ao_python_em_instantes_utc() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("dentro")) {
			String h = OraculoDoPython.JSON.writeValueAsString(l.get(0));
			String fuso = l.get(1).asString();
			ZonedDateTime quando = Instant.parse(l.get(2).asString()).atZone(ZoneOffset.UTC);
			config(numA, "horario_json", h, "fuso", fuso);
			boolean obtido = horario.dentroDoHorario(configs.config(numA), quando);
			if (obtido != l.get(3).asBoolean()) {
				falhas.add(h + " " + fuso + " " + l.get(2) + " esperado " + l.get(3));
			}
		}
		assertThat(falhas).isEmpty();
	}

	@Test
	void ca12_12_offset_fixo_qualquer_e_convertido() {
		gravar("{\"seg\":[[\"08:00\",\"12:00\"]]}", "America/Sao_Paulo");
		// 09:00-02:00 = 08:00 em São Paulo (segunda 2026-10-19)
		var q = ZonedDateTime.of(2026, 10, 19, 9, 0, 0, 0, ZoneOffset.ofHours(-2));
		assertThat(horario.dentroDoHorario(configs.config(numA), q)).isTrue();
	}

	// port: test_qa_spec05_horario.py::test_qa_dia_da_semana_certo_em_todos_os_dias
	@Test
	void ca12_12_cada_dia_da_semana_so_vale_no_seu_dia() {
		String[] dias = {"seg", "ter", "qua", "qui", "sex", "sab", "dom"};
		for (int i = 0; i < 7; i++) {
			gravar("{\"" + dias[i] + "\":[[\"09:00\",\"11:00\"]]}", "America/Sao_Paulo");
			for (int j = 0; j < 7; j++) {
				var q = ZonedDateTime.of(2026, 10, 19 + j, 10, 0, 0, 0, ZoneId.of("America/Sao_Paulo"));
				assertThat(horario.dentroDoHorario(configs.config(numA), q)).as(dias[i] + " no dia " + j).isEqualTo(i == j);
			}
		}
	}

	// port: test_qa_spec05_horario.py::test_qa_faixa_ate_2359_e_desde_0000
	@Test
	void ca12_12_faixa_de_0000_a_2359_exclui_o_fim() {
		gravar("{\"sex\":[[\"00:00\",\"23:59\"]]}", "America/Sao_Paulo");
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 0, 0, 0))).isTrue();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 23, 58, 59))).isTrue();
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 16, 23, 59, 0))).isFalse();
	}

	private static boolean jsonValido(String texto) {
		try {
			return tools.jackson.databind.json.JsonMapper.builder().build().readTree(texto) != null && !texto.isBlank();
		}
		catch (RuntimeException invalido) {
			return false;
		}
	}

	// port: test_qa_spec05_horario.py::test_qa_vazio_ou_gravado_invalido_e_fora
	@Test
	void ca12_12_horario_gravado_invalido_e_fora_sem_excecao_e_com_warning() {
		for (String h : strings("horarios")) {
			if (!jsonValido(h)) {
				continue; // a coluna json do PostgreSQL só guarda JSON válido (F1c): o texto quebrado do Python não existe mais no banco
			}
			config(numA, "horario_json", h, "fuso", "America/Sao_Paulo");
			for (int hora = 0; hora < 24; hora += 5) {
				assertThat(dentroEm(LocalDateTime.of(2026, 10, 19, hora, 0, 0))).as(h + " " + hora).isFalse();
			}
		}
		// "{}" é válido e vazio: sem WARNING; os demais inválidos têm ("nao e json" saiu: a coluna json só guarda JSON válido)
		config(numA, "horario_json", "[]", "fuso", "America/Sao_Paulo");
		assertThat(dentroEm(LocalDateTime.of(2026, 10, 19, 9, 0, 0))).isFalse();
		assertThat(log.tem("WARNING", "Atendimento: horário ou fuso inválido na config do número " + numA + ": fora do horário"))
				.as(log.tudo()).isTrue();
	}

	// port: test_qa_spec05_horario.py::test_qa_fuso_gravado_invalido_e_fora_sem_excecao
	@Test
	void ca12_12_fuso_gravado_desconhecido_e_fora_sem_excecao_com_o_warning_do_fuso() {
		for (String fuso : strings("fusos")) {
			config(numA, "horario_json", SEXTA, "fuso", fuso);
			relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0, 0));
			assertThat(horario.dentroAgora(configs.config(numA))).as("fuso " + fuso).isFalse();
			assertThat(horario.dentroDoHorario(configs.config(numA), ZonedDateTime.of(2026, 10, 16, 9, 0, 0, 0, ZoneOffset.UTC)))
					.as("com fuso no instante, fuso " + fuso).isFalse();
		}
		config(numA, "horario_json", SEXTA, "fuso", "Nao/Existe");
		assertThat(horario.dentroAgora(configs.config(numA))).isFalse();
		assertThat(log.tem("WARNING", "Atendimento: fuso inválido na config do número " + numA + ": fora do horário"))
				.as(log.tudo()).isTrue();
	}

	@Test
	void ca12_12_verificador_le_uma_vez_e_confere_muitos_momentos() {
		gravar(SEXTA, "America/Sao_Paulo");
		var v = horario.verificador(configs.config(numA));
		assertThat(v.test(ZonedDateTime.of(2026, 10, 16, 9, 0, 0, 0, ZoneId.of("America/Sao_Paulo")))).isTrue();
		assertThat(v.test(ZonedDateTime.of(2026, 10, 16, 12, 0, 0, 0, ZoneId.of("America/Sao_Paulo")))).isFalse();
		assertThat(v.test(ZonedDateTime.of(2026, 10, 16, 15, 0, 0, 0, ZoneOffset.UTC))).as("12:00 em SP").isFalse();
	}

	// port: test_qa_spec05_horario.py::test_qa_horario_invalido / test_qa_horario_valido_normalizado (validar_horario direto)
	@Test
	void ca12_12_validar_horario_mensagens_e_normalizacao_iguais_as_do_python() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("horario")) {
			Object entrada = OraculoDoPython.comoObjeto(l.get(0));
			JsonNode esperado = l.get(1);
			try {
				Object obtido = horario.validarHorario(entrada);
				if (esperado.has("erro")) {
					falhas.add(l.get(0) + " deveria recusar com " + esperado.get("erro"));
				}
				else if (!OraculoDoPython.JSON.valueToTree(obtido).equals(esperado.get("ok"))) {
					falhas.add(l.get(0) + " normalizou para " + obtido + ", esperado " + esperado.get("ok"));
				}
			}
			catch (RuntimeException erro) {
				if (!esperado.has("erro")) {
					falhas.add(l.get(0) + " lançou " + erro);
				}
				else if (!esperado.get("erro").asString().equals(erro.getMessage())
						|| !"HorarioInvalido".equals(erro.getClass().getSimpleName())) {
					falhas.add(l.get(0) + " -> " + erro.getClass().getSimpleName() + ": " + erro.getMessage() + " | esperado "
							+ esperado.get("erro"));
				}
			}
		}
		assertThat(falhas).isEmpty();
	}

	@Test
	void ca12_12_validar_horario_normaliza_faixas_em_ordem_e_feriados_sem_repeticao() {
		Object r = horario.validarHorario(Map.of("seg", List.of(List.of("13:30", "18:00"), List.of("08:00", "12:00")),
				"feriados", List.of("2026-12-25", "2026-01-01", "2026-12-25")));
		assertThat(OraculoDoPython.JSON.valueToTree(r).toString())
				.isEqualTo("{\"seg\":[[\"08:00\",\"12:00\"],[\"13:30\",\"18:00\"]],\"feriados\":[\"2026-01-01\",\"2026-12-25\"]}");
	}

	@Test
	void ca12_12_chaves_desconhecidas_cortam_a_mensagem_em_100_caracteres() {
		assertThatThrownBy(() -> horario.validarHorario(Map.of("a".repeat(300), List.of())))
				.hasMessage("chave desconhecida no horário: " + "a".repeat(100) + " (use seg, ter, qua, qui, sex, sab, dom, feriados)");
	}

	// port: test_qa_spec05_horario.py::test_qa_fuso_invalido_422 / test_qa_fuso_valido (validar_fuso direto)
	@Test
	void ca12_12_validar_fuso_mensagens_iguais_as_do_python_com_corte_em_64() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("fuso")) {
			Object entrada = OraculoDoPython.comoObjeto(l.get(0));
			JsonNode esperado = l.get(1);
			try {
				Object obtido = horario.validarFuso(entrada);
				if (esperado.has("erro") || !esperado.get("ok").asString().equals(obtido)) {
					falhas.add(l.get(0) + " -> " + obtido + " | esperado " + esperado);
				}
			}
			catch (RuntimeException erro) {
				if (!esperado.has("erro") || !esperado.get("erro").asString().equals(erro.getMessage())) {
					falhas.add(l.get(0) + " -> " + erro.getClass().getSimpleName() + ": " + erro.getMessage() + " | esperado " + esperado);
				}
			}
		}
		assertThat(falhas).isEmpty();
	}

	@Test
	void ca12_12_o_sistema_nao_depende_do_fuso_do_processo_nem_do_relogio_real() {
		// RelogioDeTeste tem fuso fixo; a data de hoje vem do Clock, nunca do relógio da máquina
		assertThat(relogio.getZone()).isEqualTo(RelogioDeTeste.ZONA);
		gravar(SEXTA, "America/Sao_Paulo");
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0, 0));
		assertThat(horario.dentroAgora(configs.config(numA))).isTrue();
	}
}
