package br.com.confirmia.assistente.agenda;

import java.time.DayOfWeek;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * O pedido para entrar na lista de espera (AG6, DG6.7 e DG6.8): a conversa que espera, o serviço, o profissional preferido (opcional) e a preferência de dias da semana e períodos (vazios: qualquer
 * horário). {@code origem} é {@code ia}, {@code painel} ou {@code grupo}.
 */
public record PedidoDeEspera(long agendaId, long servicoId, @Nullable Long recursoId, long conversaId, Set<DayOfWeek> dias, Set<Periodo> periodos,
		Origem origem) {
}
