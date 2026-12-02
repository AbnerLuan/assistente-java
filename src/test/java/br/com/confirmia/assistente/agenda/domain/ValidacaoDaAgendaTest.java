package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.Tipo;

/** CAG1.12 (unidade): uma regra por caso, com a mensagem em português no campo. */
class ValidacaoDaAgendaTest {

	private static Agenda agenda() {
		return Agenda.padrao("Agenda", "America/Sao_Paulo", "{\"seg\":[[\"08:00\",\"12:00\"]]}");
	}

	private static Servico servico(int duracao, Integer pausaInicio, Integer pausa) {
		return new Servico(null, 1, "Corte", duracao, pausaInicio, pausa, 0, true, "", true, List.of());
	}

	private static Map<String, String> campos(Runnable acao) {
		var erro = org.junit.jupiter.api.Assertions.assertThrows(ErrosDeValidacao.class, acao::run);
		return erro.campos();
	}

	@Test
	void agenda_valida_passa_e_normaliza_o_expediente() {
		var ok = ValidacaoDaAgenda.validar(
				Agenda.padrao("Agenda", " America/Sao_Paulo ", "{\"seg\":[[\"13:00\",\"18:00\"],[\"08:00\",\"12:00\"]],\"feriados\":[\"2026-12-25\"]}"));
		assertThat(ok.fuso()).isEqualTo("America/Sao_Paulo");
		assertThat(ok.expedienteJson()).isEqualTo("{\"seg\":[[\"08:00\",\"12:00\"],[\"13:00\",\"18:00\"]],\"feriados\":[\"2026-12-25\"]}");
	}

	@Test
	void nome_vazio_ou_longo() {
		assertThat(campos(() -> ValidacaoDaAgenda.validar(Agenda.padrao("", "America/Sao_Paulo", "{}")))).containsEntry("nome", "informe de 1 a 60 caracteres");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(Agenda.padrao("x".repeat(61), "America/Sao_Paulo", "{}")))).containsKey("nome");
	}

	@Test
	void fuso_desconhecido_e_expediente_com_faixa_invertida_ou_sobreposta() {
		assertThat(campos(() -> ValidacaoDaAgenda.validar(Agenda.padrao("A", "Marte/Olympus", "{}")))).containsEntry("fuso",
				"fuso desconhecido: Marte/Olympus");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(Agenda.padrao("A", "America/Sao_Paulo", "{\"seg\":[[\"12:00\",\"08:00\"]]}"))))
				.containsKey("expediente");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(Agenda.padrao("A", "America/Sao_Paulo", "{\"seg\":[[\"08:00\",\"12:00\"],[\"11:00\",\"13:00\"]]}")))
				.get("expediente"))
				.contains("se sobrepõem");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(Agenda.padrao("A", "America/Sao_Paulo", "isto não é json")))).containsKey("expediente");
	}

	@Test
	void passo_fora_da_lista_e_confirmacao_hora_malformada() {
		var a = agenda();
		var passo = new Agenda(null, a.nome(), a.fuso(), a.expedienteJson(), false, "marca", 120, 30, 25, 3, 3, 2, "equilibrio", 2, 720, true, "17:00", null,
				true, null, null);
		assertThat(campos(() -> ValidacaoDaAgenda.validar(passo))).containsEntry("passo_min", "use 5, 10, 15, 20, 30 ou 60 minutos");
		var hora = new Agenda(null, a.nome(), a.fuso(), a.expedienteJson(), false, "marca", 120, 30, 30, 3, 3, 2, "equilibrio", 2, 720, true, "9:00", null,
				true, null, null);
		assertThat(campos(() -> ValidacaoDaAgenda.validar(hora))).containsKey("confirmacao_hora");
		var limites = new Agenda(null, a.nome(), a.fuso(), a.expedienteJson(), false, "x", -1, 91, 30, 5, 11, 169, "x", 21, 4, true, "17:00", 29, true, "",
				"y".repeat(301));
		assertThat(campos(() -> ValidacaoDaAgenda.validar(limites))).containsKeys("modo_ia", "antecedencia_min", "horizonte_dias", "ofertas",
				"max_futuros_por_contato",
				"ia_altera_ate_horas", "distribuicao", "sugerir_apos_faltas", "pendente_validade_min", "lembrete_min_antes", "texto_confirmacao",
				"texto_lembrete");
	}

	@Test
	void duracao_fora_de_5_a_480() {
		assertThat(campos(() -> ValidacaoDaAgenda.validar(servico(4, null, null)))).containsKey("duracao_min");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(servico(481, null, null)))).containsKey("duracao_min");
		assertThat(ValidacaoDaAgenda.validar(servico(5, null, null)).duracaoMin()).isEqualTo(5);
	}

	@Test
	void pausa_sem_o_par_fora_da_duracao_ou_com_menos_de_5_minutos() {
		assertThat(campos(() -> ValidacaoDaAgenda.validar(servico(60, 20, null)))).containsKey("pausa_min");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(servico(60, null, 20)))).containsKey("pausa_min");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(servico(60, 30, 30)))).containsEntry("pausa_min",
				"a pausa precisa terminar pelo menos 5 minutos antes do fim do serviço");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(servico(60, 4, 10)))).containsKey("pausa_inicio_min");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(servico(60, 10, 4)))).containsKey("pausa_min");
		assertThat(ValidacaoDaAgenda.validar(servico(60, 5, 50)).pausaMin()).isEqualTo(50);
	}

	@Test
	void recurso_com_nome_vazio_e_expediente_proprio_invalido() {
		assertThat(campos(() -> ValidacaoDaAgenda.validar(new Recurso(null, 1, Tipo.SALA, "", null, 0, true)))).containsKey("nome");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(new Recurso(null, 1, Tipo.SALA, "Sala", "{\"seg\":[[\"25:00\",\"26:00\"]]}", 0, true))))
				.containsKey("expediente");
		assertThat(campos(() -> ValidacaoDaAgenda.validar(new Recurso(null, 1, Tipo.SALA, "Sala", null, -1, true)))).containsKey("ordem");
		assertThat(ValidacaoDaAgenda.validar(new Recurso(null, 1, Tipo.SALA, "Sala", null, 0, true)).expedienteJson()).isNull();
	}

	@Test
	void sem_erro_nao_lanca() {
		assertThatThrownBy(() -> ValidacaoDaAgenda.validar(Agenda.padrao("", "x", "{}"))).isInstanceOf(ErrosDeValidacao.class);
		assertThat(ValidacaoDaAgenda.validar(agenda()).nome()).isEqualTo("Agenda");
	}
}
