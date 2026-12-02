package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.RecursoComUso;
import br.com.confirmia.assistente.agenda.ServicoComUso;
import br.com.confirmia.assistente.agenda.VisaoDaConfiguracao;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** As leituras da agenda (AG2). O portão fecha antes de qualquer tabela da agenda ser lida. */
@Component
@NoPerfilAtendimento
public class ConsultasDaAgendaPadrao implements ConsultasDaAgenda {

	private final RepositorioDaAgenda repositorio;
	private final PortaoDaAgenda portao;
	private final Clock relogio;

	public ConsultasDaAgendaPadrao(RepositorioDaAgenda repositorio, PortaoDaAgenda portao, Clock relogio) {
		this.repositorio = repositorio;
		this.portao = portao;
		this.relogio = relogio;
	}

	@Override
	public VisaoDaConfiguracao configuracao() {
		portao.exigir();
		Agenda agenda = repositorio.agendaDoCliente().orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
		long id = agenda.id();
		var agora = relogio.instant();
		Map<Long, Long> porRecurso = repositorio.futurosPorRecurso(id, agora);
		Map<Long, Long> porServico = repositorio.futurosPorServico(id, agora);
		var recursos = repositorio.recursosDaAgenda(id).stream().map(r -> new RecursoComUso(r, porRecurso.getOrDefault(r.id(), 0L))).toList();
		var servicos = repositorio.servicosDaAgenda(id).stream().map(s -> new ServicoComUso(s, porServico.getOrDefault(s.id(), 0L))).toList();
		return new VisaoDaConfiguracao(agenda, repositorio.ligadaEm(id).orElse(null), recursos, servicos);
	}
}
