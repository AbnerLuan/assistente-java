package br.com.confirmia.assistente.numeros;

/** {@code {"ok": true}}. */
public record Confirmacao(boolean ok) {

	static final Confirmacao OK = new Confirmacao(true);
}
