package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * O pedido ao motor: os horários livres de um serviço entre {@code de} e {@code ate}, no máximo {@code quantidade}. {@code recursoPreferido} só desempata; {@code recursoFixo} limita o tipo dele a esse
 * recurso (a equipe que escolheu quem atende, DAG3.6); {@code ignorarCompromisso} não conta as ocupações desse compromisso (mover sem conflitar consigo mesmo).
 */
public record ConsultaDeHorarios(long agendaId, long servicoId, Instant de, Instant ate, @Nullable Long recursoPreferido, @Nullable Periodo periodo,
		int quantidade, @Nullable Long recursoFixo, @Nullable Long ignorarCompromisso) {

	public ConsultaDeHorarios(long agendaId, long servicoId, Instant de, Instant ate, @Nullable Long recursoPreferido, @Nullable Periodo periodo,
			int quantidade) {
		this(agendaId, servicoId, de, ate, recursoPreferido, periodo, quantidade, null, null);
	}
}
