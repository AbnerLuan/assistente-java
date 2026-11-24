package br.com.confirmia.assistente.atendimento;

import org.jspecify.annotations.Nullable;

/**
 * O passo 1 decidiu transferir em vez de pedir (spec 07). {@code transferida}: o estado já mudou (limite_hora, sem mensagem ao
 * cliente); senão a mensagem de transferência sai antes, ainda sob o lock, conferida contra {@code ultimaMsgClienteId}.
 */
public record Automatica(String motivo, @Nullable Long ultimaMsgClienteId, boolean transferida) implements Preparacao {
}
