package br.com.confirmia.assistente.agenda;

import java.time.Instant;

/** Um intervalo livre de um profissional no dia (AG7, DG7.9): do {@code inicio} ao {@code fim}, dentro do expediente dele e sem compromisso nem bloqueio. */
public record VaoLivre(Instant inicio, Instant fim, long recursoId, String recursoNome) {
}
