package br.com.confirmia.assistente.agenda;

import org.jspecify.annotations.Nullable;

/** O contato de uma conversa como a agenda o precisa (DAG3.7): o nome (o apelido ou o telefone), o telefone em dígitos (nulo se o jid não é um telefone) e o número da conversa. */
public record ContatoDaConversa(String nome, @Nullable String telefone, long numeroId) {
}
