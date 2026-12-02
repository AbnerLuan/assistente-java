package br.com.confirmia.assistente.agenda;

/**
 * Evento de domínio (AG4, DG4.7): uma operação da agenda gravou o evento {@code eventoId} ({@code criado}, {@code aprovado}, {@code remarcado}, {@code cancelado}, {@code expirado}, ...) do
 * compromisso. Publicado depois do commit; quem ouve (os efeitos do atendimento) não participa da transação e deve ser idempotente pelo {@code eventoId}.
 */
public record CompromissoMudou(long compromissoId, long eventoId, String tipo, Origem origem) {
}
