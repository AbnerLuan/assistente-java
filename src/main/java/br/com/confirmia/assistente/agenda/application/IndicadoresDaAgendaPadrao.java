package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ForaDoHorario;
import br.com.confirmia.assistente.agenda.Indicadores;
import br.com.confirmia.assistente.agenda.Indicadores.Confirmacao;
import br.com.confirmia.assistente.agenda.Indicadores.Faltas;
import br.com.confirmia.assistente.agenda.Indicadores.ForaDoHorarioDaIa;
import br.com.confirmia.assistente.agenda.Indicadores.OcupacaoDoProfissional;
import br.com.confirmia.assistente.agenda.Indicadores.PorOrigem;
import br.com.confirmia.assistente.agenda.IndicadoresDaAgenda;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.domain.Expediente;
import br.com.confirmia.assistente.agenda.domain.Intervalo;
import br.com.confirmia.assistente.agenda.domain.OcupacaoDoRecurso;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDosIndicadores;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os indicadores da agenda (AG8, DG8.3), calculados na hora do pedido, numa transação só (um retrato): nenhuma tabela de agregados (CAG8.2). Por agenda, e somados quando são todas.
 */
@Component
@NoPerfilAtendimento
public class IndicadoresDaAgendaPadrao implements IndicadoresDaAgenda {

	private final RepositorioDaAgenda agendas;
	private final RepositorioDosIndicadores indicadores;
	private final TransactionTemplate transacao;
	private final Clock relogio;

	public IndicadoresDaAgendaPadrao(RepositorioDaAgenda agendas, RepositorioDosIndicadores indicadores, TransactionTemplate transacao, Clock relogio) {
		this.agendas = agendas;
		this.indicadores = indicadores;
		this.transacao = transacao;
		this.relogio = relogio;
	}

	@Override
	public Indicadores calcular(@Nullable Long agendaId, LocalDate de, LocalDate ate, ForaDoHorario regra) {
		return Objects.requireNonNull(transacao.execute(status -> {
			List<Agenda> doCalculo = agendaId == null ? agendas.agendas()
					: List.of(agendas.agenda(agendaId).orElseThrow(() -> new ErroDaAgenda("nao_encontrado")));
			var partes = new ArrayList<Indicadores>();
			Instant agora = relogio.instant();
			for (Agenda agenda : doCalculo) {
				partes.add(daAgenda(agenda, de, ate, regra, agora));
			}
			return partes.size() == 1 ? partes.getFirst() : Indicadores.somar(partes);
		}));
	}

	@Override
	public boolean temMovimento(LocalDate de, LocalDate ate) {
		return Objects.requireNonNull(transacao.execute(status -> {
			for (Agenda agenda : agendas.agendas()) {
				ZoneId fuso = ZoneId.of(agenda.fuso());
				if (indicadores.temEvento(agenda.idGravado(), de.atStartOfDay(fuso).toInstant(), ate.plusDays(1).atStartOfDay(fuso).toInstant())) {
					return true;
				}
			}
			return false;
		}));
	}

	@Override
	public List<EnvioDoPeriodo> enviosAtivos(LocalDate de, LocalDate ate) {
		return Objects.requireNonNull(transacao.execute(status -> {
			ZoneId fuso = agendas.agendaDoCliente().map(a -> ZoneId.of(a.fuso())).orElse(ZoneId.of("UTC"));
			return indicadores.enviosAtivos(de.atStartOfDay(fuso).toInstant(), ate.plusDays(1).atStartOfDay(fuso).toInstant());
		}));
	}

	private Indicadores daAgenda(Agenda agenda, LocalDate de, LocalDate ate, ForaDoHorario regra, Instant agora) {
		long id = agenda.idGravado();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		Instant inicio = de.atStartOfDay(fuso).toInstant();
		Instant fim = ate.plusDays(1).atStartOfDay(fuso).toInstant();
		var daEquipe = indicadores.marcadosDaEquipe(id, inicio, fim);
		var daIa = indicadores.marcadosPelaIa(id, inicio, fim);
		long[] fora = foraDoHorario(daIa, regra);
		var marcados = new PorOrigem(daIa.size(), daEquipe.painel(), daEquipe.grupo());
		var confirmacoes = indicadores.confirmacoes(id, inicio, fim);
		var passados = indicadores.situacoesDosPassados(id, inicio, fim, agora);
		return new Indicadores(marcados, ForaDoHorarioDaIa.de(daIa.size(), fora[0], fora[1], fora[2]),
				indicadores.eventosPorOrigem(id, "remarcado", inicio, fim),
				indicadores.eventosPorOrigem(id, "cancelado", inicio, fim), indicadores.eventos(id, "expirado", inicio, fim),
				Confirmacao.de(confirmacoes.pedidas(), confirmacoes.confirmadas()), Faltas.de(passados.atendidos(), passados.faltas(), passados.semRegistro()),
				indicadores.recuperadosPelaEspera(id, inicio, fim), ocupacao(agenda, fuso, de, ate, inicio, fim));
	}

	/** Feriado, fim de semana e noite dos marcados pela IA; quem não tem conversa (número desconhecido) não conta como fora. */
	private static long[] foraDoHorario(List<RepositorioDosIndicadores.MarcadoPelaIa> marcados, ForaDoHorario regra) {
		long[] contagem = new long[3];
		for (var m : marcados) {
			if (m.numeroId() == null) {
				continue;
			}
			ForaDoHorario.Categoria categoria = regra.categoria(m.numeroId(), m.em());
			if (categoria == null) {
				continue;
			}
			switch (categoria) {
				case FERIADO -> contagem[0]++;
				case FIM_DE_SEMANA -> contagem[1]++;
				case NOITE -> contagem[2]++;
			}
		}
		return contagem;
	}

	private List<OcupacaoDoProfissional> ocupacao(Agenda agenda, ZoneId fuso, LocalDate de, LocalDate ate, Instant inicio, Instant fim) {
		long id = agenda.idGravado();
		Map<Long, List<Intervalo>> ocupacoes = indicadores.ocupacoesDosProfissionais(id, inicio, fim);
		var bloqueios = agendas.bloqueios(id, inicio, fim);
		Map<Long, Expediente> expedientes = new HashMap<>();
		var saida = new ArrayList<OcupacaoDoProfissional>();
		Expediente daAgenda = Expediente.de(agenda.expedienteJson(), fuso);
		for (Recurso profissional : indicadores.profissionais(id)) {
			long recursoId = profissional.idGravado();
			List<Intervalo> ocupadas = ocupacoes.getOrDefault(recursoId, List.of());
			if (!profissional.ativo() && ocupadas.isEmpty()) {
				continue;
			}
			Expediente expediente = expedientes.computeIfAbsent(recursoId,
					k -> profissional.expedienteJson() == null ? daAgenda : Expediente.de(profissional.expedienteJson(), fuso));
			var dele = bloqueios.stream().filter(b -> b.recursoId() == null || b.recursoId() == recursoId).map(b -> b.periodo()).toList();
			var calculo = OcupacaoDoRecurso.calcular(expediente, de, ate, dele, ocupadas);
			saida.add(
					new OcupacaoDoProfissional(recursoId, profissional.nome(), calculo.minutosDeExpediente(), calculo.minutosOcupados(), calculo.percentual()));
		}
		return saida;
	}
}
