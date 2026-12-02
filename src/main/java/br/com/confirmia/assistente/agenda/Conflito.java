package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/** Um compromisso que ocupa um dos recursos da marcação no período dela (DAG3.4). */
public record Conflito(long compromissoId, Instant inicio, Instant fim, String contatoNome, @Nullable String servicoNome, String recursoNome) {
}
