package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/** O pedido ao motor: os horários livres de um serviço entre {@code de} e {@code ate}, no máximo {@code quantidade}. */
public record ConsultaDeHorarios(long agendaId, long servicoId, Instant de, Instant ate, @Nullable Long recursoPreferido, @Nullable Periodo periodo,
		int quantidade) {
}
