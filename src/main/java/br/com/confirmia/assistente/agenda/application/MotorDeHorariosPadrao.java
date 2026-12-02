package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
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
			var servico = repositorio.servico(agenda.idGravado(), consulta.servicoId()).filter(s -> s.ativo())
					.orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			// Limita a janela ao que o motor pode oferecer antes de qualquer conta com ela: Instant.MAX (ou MIN) estouraria na margem de um dia
			Instant agora = relogio.instant();
			ZoneId fuso = ZoneId.of(agenda.fuso());
			Instant horizonte = agora.atZone(fuso).toLocalDate().plusDays(agenda.horizonteDias() + 1L).atStartOfDay(fuso).toInstant();
			// o começo nunca passa de um dia antes de agora (nada antes de agora é oferecido, e um dia basta para o cálculo continuar no mesmo dia local)
			Instant de = consulta.de().isBefore(agora.minus(java.time.Duration.ofDays(1))) ? agora.minus(java.time.Duration.ofDays(1)) : consulta.de();
			Instant ate = consulta.ate().isAfter(horizonte) ? horizonte : consulta.ate();
			if (!ate.isAfter(de)) {
				return List.<Opcao>of();
			}
			var montado = retratos.montar(agenda, servico, de, ate, consulta.ignorarCompromisso(), consulta.recursoFixo());
			if (montado.faltaRecurso()) {
				return List.<Opcao>of();
			}
			return montado.calculo().calcular(agora, de, ate, consulta.recursoPreferido(), consulta.periodo(), consulta.quantidade());
		}));
	}
}
