package br.com.confirmia.assistente.atendimento;

/**
 * O que o passo 1 do agendador decidiu fazer com a conversa: pedir ao provedor ({@link Preparado}) ou transferir em vez de pedir
 * ({@link Automatica}). "Nada a pedir" é {@code null}.
 */
sealed interface Preparacao permits Preparado, Automatica {
}
