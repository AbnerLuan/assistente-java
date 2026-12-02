package br.com.confirmia.assistente.agenda;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.agenda.application.IndicadoresDaAgendaPadrao;
import br.com.confirmia.assistente.agenda.infra.RepositorioDosIndicadores;

/**
 * O cenário fixo dos indicadores da agenda (AG8, CAG8.2): a semana de 21 a 27/12/2026 (feriado na sexta 25), eventos de todas as origens e situações, a IA marcando de dia, à noite, no
 * feriado e no fim de semana, um pendente aprovado depois e outro que expirou, a ocupação com pausa, encaixe e corte, e um bloqueio. Os valores esperados estão escritos à mão nos testes.
 * Agora: terça 29/12/2026 10:00 (tudo da semana já passou). Tudo em São Paulo (UTC-3).
 */
final class CenarioDosIndicadores {

	static final LocalDate DE = LocalDate.of(2026, 12, 21);
	static final LocalDate ATE = LocalDate.of(2026, 12, 27);
	static final String EXPEDIENTE = "{\"seg\":[[\"09:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"qui\":[[\"09:00\",\"18:00\"]],"
			+ "\"sex\":[[\"09:00\",\"18:00\"]],\"feriados\":[\"2026-12-25\"]}";

	final AgendaDeTeste t;
	final IndicadoresDaAgendaPadrao indicadores;
	long biaId;
	private final List<String> comandos = new ArrayList<>();

	/** O número 1 tem horário (seg a sex 08:00-18:00, feriado 25/12); o número 2 não tem horário configurado. */
	static final ForaDoHorario REGRA = (numeroId, quando) -> {
		if (numeroId != 1) {
			return null;
		}
		var local = quando.atZone(AgendaDeTeste.SP);
		if (local.toLocalDate().equals(LocalDate.of(2026, 12, 25))) {
			return ForaDoHorario.Categoria.FERIADO;
		}
		if (local.getDayOfWeek().getValue() >= 6) {
			return ForaDoHorario.Categoria.FIM_DE_SEMANA;
		}
		LocalTime hora = local.toLocalTime();
		return hora.isBefore(LocalTime.of(8, 0)) || !hora.isBefore(LocalTime.of(18, 0)) ? ForaDoHorario.Categoria.NOITE : null;
	};

	CenarioDosIndicadores(AgendaDeTeste t) {
		this.t = t;
		this.indicadores = new IndicadoresDaAgendaPadrao(t.repositorio, new RepositorioDosIndicadores(JdbcClient.create(t.fonte)), t.transacao, t.relogio);
	}

	/** "2026-12-21T10:00" em São Paulo, como literal do PostgreSQL. */
	static String l(String local) {
		return "'" + LocalDateTime.parse(local).toLocalDate() + " " + LocalDateTime.parse(local).toLocalTime() + "-03'::timestamptz";
	}

	void montar() {
		t.relogio.definir(LocalDateTime.of(2026, 12, 29, 10, 0));
		t.semearConversa(1, 11, "jid-um");
		t.semearConversa(2, 21, "jid-dois");
		biaId = t.configuracao.salvarRecurso(new Recurso(null, t.agendaId, Tipo.PROFISSIONAL, "Bia", "{\"qua\":[[\"09:00\",\"12:00\"]]}", 1, true)).id();
		// uma sala e uma profissional desativada sem uso: não entram na ocupação
		t.configuracao.salvarRecurso(new Recurso(null, t.agendaId, Tipo.SALA, "Sala 1", null, 2, true));
		t.configuracao.salvarRecurso(new Recurso(null, t.agendaId, Tipo.PROFISSIONAL, "Ex-profissional", null, 3, false));
		comandos.add("UPDATE agenda SET expediente_json = '" + EXPEDIENTE + "'::jsonb WHERE id = " + t.agendaId);

		// A IA
		compromisso(101, "ia", 11, "atendido", "2026-12-22T09:00", "2026-12-22T10:00");
		evento(101, "criado", "ia", "2026-12-21T10:00");
		evento(101, "remarcado", "painel", "2026-12-21T15:00");
		compromisso(102, "ia", 11, "faltou", "2026-12-23T15:00", "2026-12-23T16:00");
		evento(102, "criado", "ia", "2026-12-21T22:30");
		evento(102, "remarcado", "ia", "2026-12-22T09:00");
		compromisso(103, "ia", 11, "marcado", "2026-12-28T10:00", "2026-12-28T11:00");
		evento(103, "criado", "ia", "2026-12-25T11:00");
		compromisso(104, "ia", 11, "cancelado", "2026-12-30T10:00", "2026-12-30T11:00");
		evento(104, "criado", "ia", "2026-12-26T15:00");
		evento(104, "cancelado", "ia", "2026-12-26T16:00");
		evento(104, "oferta_da_espera", "sistema", "2026-12-26T14:00");
		compromisso(105, "ia", 21, "confirmado", "2026-12-24T10:00", "2026-12-24T11:00");
		evento(105, "criado", "ia", "2026-12-22T23:00");
		evento(105, "confirmacao_pedida", "sistema", "2026-12-23T17:00");
		evento(105, "confirmado", "ia", "2026-12-23T18:00");
		// pendente da IA aprovado pelo painel no sábado: conta como marcado pela IA no momento da aprovação; veio da lista de espera
		compromisso(106, "ia", 11, "marcado", "2026-12-29T14:00", "2026-12-29T15:00");
		evento(106, "criado", "ia", "2026-12-22T08:00");
		evento(106, "oferta_da_espera", "sistema", "2026-12-25T10:00");
		evento(106, "aprovado", "painel", "2026-12-26T09:00");
		// pendente da IA que expirou: não conta
		compromisso(107, "ia", 11, "cancelado", "2026-12-30T10:00", "2026-12-30T11:00");
		evento(107, "criado", "ia", "2026-12-23T10:00");
		evento(107, "expirado", "sistema", "2026-12-24T00:00");
		// fora do período: antes e depois
		compromisso(108, "ia", 11, "atendido", "2026-12-22T11:00", "2026-12-22T12:00");
		evento(108, "criado", "ia", "2026-12-20T23:00");
		compromisso(109, "ia", 11, "marcado", "2026-12-30T10:00", "2026-12-30T11:00");
		evento(109, "criado", "ia", "2026-12-28T00:30");
		// o painel e o grupo
		compromisso(110, "painel", null, "atendido", "2026-12-22T16:00", "2026-12-22T17:00");
		evento(110, "criado", "painel", "2026-12-22T09:00");
		compromisso(111, "painel", null, "cancelado", "2026-12-24T09:00", "2026-12-24T10:00");
		evento(111, "criado", "painel", "2026-12-23T09:00");
		evento(111, "cancelado", "painel", "2026-12-23T10:00");
		compromisso(112, "grupo", null, "cancelado", "2026-12-24T15:00", "2026-12-24T16:00");
		evento(112, "criado", "grupo", "2026-12-24T09:00");
		evento(112, "cancelado", "grupo", "2026-12-24T12:00");
		// a confirmação: pedida em quatro, confirmada antes do início em duas (105, 113, 116: três), e uma só depois do início (115)
		compromisso(113, "painel", null, "confirmado", "2026-12-22T10:00", "2026-12-22T11:00");
		evento(113, "confirmacao_pedida", "sistema", "2026-12-21T17:00");
		evento(113, "confirmado", "ia", "2026-12-21T18:00");
		compromisso(114, "painel", null, "marcado", "2026-12-23T11:00", "2026-12-23T12:00");
		evento(114, "confirmacao_pedida", "sistema", "2026-12-22T17:00");
		compromisso(115, "painel", null, "atendido", "2026-12-24T11:00", "2026-12-24T12:00");
		evento(115, "confirmacao_pedida", "sistema", "2026-12-23T17:00");
		evento(115, "confirmado", "painel", "2026-12-24T12:00");
		compromisso(116, "painel", null, "marcado", "2026-12-23T14:00", "2026-12-23T15:00");
		evento(116, "confirmacao_pedida", "sistema", "2026-12-22T17:00");
		evento(116, "confirmado", "ia", "2026-12-23T09:00");
		// a ocupação da Carla: pausa (117), encaixe (118), uma tarde (119), um corte no fim do período (120); a Bia (121)
		compromisso(117, "painel", null, "atendido", "2026-12-21T10:00", "2026-12-21T11:30");
		ocupacao(117, t.carlaId, "2026-12-21T10:00", "2026-12-21T10:30", false);
		ocupacao(117, t.carlaId, "2026-12-21T10:45", "2026-12-21T11:30", false);
		compromisso(118, "painel", null, "atendido", "2026-12-21T10:00", "2026-12-21T10:20");
		ocupacao(118, t.carlaId, "2026-12-21T10:00", "2026-12-21T10:20", true);
		compromisso(119, "painel", null, "faltou", "2026-12-22T14:00", "2026-12-22T15:00");
		ocupacao(119, t.carlaId, "2026-12-22T14:00", "2026-12-22T15:00", false);
		compromisso(120, "painel", null, "marcado", "2026-12-27T23:30", "2026-12-28T00:30");
		ocupacao(120, t.carlaId, "2026-12-27T23:30", "2026-12-28T00:30", false);
		compromisso(121, "painel", null, "atendido", "2026-12-23T10:00", "2026-12-23T11:00");
		ocupacao(121, biaId, "2026-12-23T10:00", "2026-12-23T11:00", false);
		// os bloqueios: da Carla (terça 12:00-13:00), da agenda inteira (quarta 12:00-13:00) e da Carla na quarta (12:30-13:30, sobrepõe o anterior), da Bia (quarta 09:00-10:00)
		bloqueio(t.carlaId, "2026-12-22T12:00", "2026-12-22T13:00");
		bloqueio(null, "2026-12-23T12:00", "2026-12-23T13:00");
		bloqueio(t.carlaId, "2026-12-23T12:30", "2026-12-23T13:30");
		bloqueio(biaId, "2026-12-23T09:00", "2026-12-23T10:00");
		t.banco.semearComoDono(t.cliente, comandos.toArray(String[]::new));
		comandos.clear();
	}

	private void compromisso(long id, String origem, Integer conversa, String situacao, String inicio, String fim) {
		boolean encaixe = id == 118;
		comandos.add(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, encaixe, criado_em, atualizado_em) VALUES ("
						+ id + ", "
						+ t.agendaId + ", " + t.corteId + ", " + conversa + ", 'Contato " + id + "', " + l(inicio) + ", " + l(fim) + ", '" + situacao + "', '"
						+ origem + "', " + encaixe
						+ ", now(), now())");
	}

	private void evento(long compromisso, String tipo, String origem, String em) {
		comandos.add(
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (" + compromisso + ", '" + tipo + "', '" + origem + "', " + l(em) + ")");
	}

	private void ocupacao(long compromisso, long recurso, String inicio, String fim, boolean encaixe) {
		comandos.add("INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo, encaixe) VALUES (" + compromisso + ", " + recurso + ", tstzrange("
				+ l(inicio) + ", " + l(fim) + ", '[)'), "
				+ encaixe + ")");
	}

	private void bloqueio(Long recurso, String inicio, String fim) {
		comandos.add("INSERT INTO agenda_bloqueio (agenda_id, recurso_id, periodo, motivo, origem, criado_em) VALUES (" + t.agendaId + ", " + recurso
				+ ", tstzrange(" + l(inicio) + ", " + l(fim)
				+ ", '[)'), '', 'painel', now())");
	}
}
