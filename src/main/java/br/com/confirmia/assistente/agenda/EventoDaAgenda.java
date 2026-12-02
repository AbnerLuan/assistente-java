package br.com.confirmia.assistente.agenda;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/** Um evento gravado de um compromisso (AG4, DG4.7), com o compromisso como está agora: o que os efeitos do atendimento leem. */
public record EventoDaAgenda(long id, Compromisso compromisso, String tipo, Origem origem, @Nullable Instant deInicio, @Nullable Instant paraInicio) {
}
