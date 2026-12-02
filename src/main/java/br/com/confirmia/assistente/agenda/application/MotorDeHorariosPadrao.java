package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** O motor de horários sobre o banco: lê o retrato e entrega ao cálculo puro ({@code CalculoDeOfertas}). Com o portão fechado, recusa sem ler tabela da agenda (DA6). */
@Component
@NoPerfilAtendimento
public class MotorDeHorariosPadrao implements MotorDeHorarios {

	private final RepositorioDaAgenda repositorio;
	private final PortaoDaAgenda portao;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final RetratosDaAgenda retratos;

	public MotorDeHorariosPadrao(RepositorioDaAgenda repositorio, PortaoDaAgenda portao, TransactionTemplate transacao, Clock relogio) {
		this.repositorio = repositorio;
		this.portao = portao;
		this.transacao = transacao;
		this.relogio = relogio;
		this.retratos = new RetratosDaAgenda(repositorio);
	}

	@Override
	public List<Opcao> horariosLivres(ConsultaDeHorarios consulta) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> {
			var agenda = repositorio.agenda(consulta.agendaId()).orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			var servico = repositorio.servico(agenda.id(), consulta.servicoId()).filter(s -> s.ativo()).orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			var montado = retratos.montar(agenda, servico, consulta.de(), consulta.ate());
			if (montado.faltaRecurso()) {
				return List.<Opcao>of();
			}
			return montado.calculo().calcular(relogio.instant(), consulta.de(), consulta.ate(), consulta.recursoPreferido(), consulta.periodo(), consulta.quantidade());
		}));
	}
}
