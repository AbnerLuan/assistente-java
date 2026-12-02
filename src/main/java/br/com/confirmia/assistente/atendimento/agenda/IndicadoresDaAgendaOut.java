package br.com.confirmia.assistente.atendimento.agenda;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.agenda.Indicadores;

/**
 * A resposta de {@code GET /api/cliente/indicadores/agenda} (AG8, DG8.4): só números (nenhum nome de contato nem telefone; o nome do profissional é da equipe da clínica). Os percentuais
 * têm uma casa e vêm {@code null} quando não há com o que dividir.
 */
@JsonPropertyOrder({"periodo", "marcados", "fora_do_horario", "remarcados", "cancelados", "expirados", "confirmacao", "faltas", "recuperados_pela_espera",
		"ocupacao"})
public record IndicadoresDaAgendaOut(Periodo periodo, PorOrigem marcados, @JsonProperty("fora_do_horario") ForaDoHorario foraDoHorario,
		PorOrigem remarcados, PorOrigem cancelados, long expirados, Confirmacao confirmacao, Faltas faltas,
		@JsonProperty("recuperados_pela_espera") long recuperadosPelaEspera, List<Ocupacao> ocupacao) {

	public record Periodo(String desde, String ate, int dias) {
	}

	public record PorOrigem(long ia, long painel, long grupo, long total) {
	}

	public record ForaDoHorario(long total, @Nullable Double percentual, long feriado,
			@JsonProperty("fim_de_semana") long fimDeSemana, long noite) {
	}

	public record Confirmacao(long pedidas, long confirmadas, @Nullable Double taxa) {
	}

	public record Faltas(long atendidos, long faltas, @Nullable Double taxa, @JsonProperty("sem_registro") long semRegistro) {
	}

	public record Ocupacao(@JsonProperty("recurso_id") long recursoId, String nome,
			@JsonProperty("minutos_de_expediente") long minutosDeExpediente,
			@JsonProperty("minutos_ocupados") long minutosOcupados, @Nullable Double percentual) {
	}

	private static PorOrigem de(Indicadores.PorOrigem o) {
		return new PorOrigem(o.ia(), o.painel(), o.grupo(), o.total());
	}

	public static IndicadoresDaAgendaOut de(String desde, String ate, int dias, Indicadores i) {
		var fora = i.foraDoHorario();
		return new IndicadoresDaAgendaOut(new Periodo(desde, ate, dias), de(i.marcados()),
				new ForaDoHorario(fora.total(), fora.percentual(), fora.feriado(), fora.fimDeSemana(), fora.noite()), de(i.remarcados()), de(i.cancelados()),
				i.expirados(),
				new Confirmacao(i.confirmacao().pedidas(), i.confirmacao().confirmadas(), i.confirmacao().taxa()),
				new Faltas(i.faltas().atendidos(), i.faltas().faltas(), i.faltas().taxa(), i.faltas().semRegistro()), i.recuperadosPelaEspera(),
				i.ocupacao().stream().map(o -> new Ocupacao(o.recursoId(), o.nome(), o.minutosDeExpediente(), o.minutosOcupados(), o.percentual())).toList());
	}
}
