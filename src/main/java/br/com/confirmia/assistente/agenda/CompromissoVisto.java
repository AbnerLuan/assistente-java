package br.com.confirmia.assistente.agenda;

import org.jspecify.annotations.Nullable;

/** Um compromisso como a tela o lê: com o nome do serviço (o serviço pode ter sido desativado depois). */
public record CompromissoVisto(Compromisso compromisso, @Nullable String servicoNome) {
}
