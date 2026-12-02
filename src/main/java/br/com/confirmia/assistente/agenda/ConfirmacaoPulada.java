package br.com.confirmia.assistente.agenda;

/** Um compromisso cuja confirmação da véspera ficou {@code pulada} no fechamento da janela, com o motivo em código ({@code teto}, {@code janela} ou {@code numero_parado}). */
public record ConfirmacaoPulada(CompromissoVisto visto, String motivo) {
}
