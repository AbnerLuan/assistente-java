package br.com.confirmia.assistente.base.google;

/** Quem o Google disse que é, já conferido: o {@code sub} (o que vincula), o e-mail verificado e o nome. */
public record IdentidadeDoGoogle(String sub, String email, String nome) {

	@Override
	public String toString() {
		return "IdentidadeDoGoogle[]";
	}
}
