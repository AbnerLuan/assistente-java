package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/** Um bloqueio gravado. */
public record Bloqueio(long id, long agendaId, @Nullable Long recursoId, Instant inicio, Instant fim, String motivo, String origem) {
}
