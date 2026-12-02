package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/** O ritmo de envio de um número da agenda (AG5, DG5.2): quando ele pode enviar de novo (o espaçamento) e até quando está pausado por falhas seguidas; nulos se nunca enviou. */
public record RitmoDoEnvio(@Nullable Instant proximoEnvioEm, @Nullable Instant pausadoAte) {
}
