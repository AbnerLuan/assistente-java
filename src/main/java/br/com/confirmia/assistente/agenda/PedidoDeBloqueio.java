package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/** O bloqueio de um período: da agenda inteira ({@code recursoId} nulo) ou de um recurso. */
public record PedidoDeBloqueio(long agendaId, @Nullable Long recursoId, Instant inicio, Instant fim, String motivo, Autor autor) {
}
