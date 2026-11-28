package br.com.confirmia.assistente.base.google;

/** Quem o Google disse que é, já conferido: o {@code sub} (o que vincula), o e-mail verificado o nome e o domínio {@code hd} (Google Workspace) quando a claim vem. */
public record IdentidadeDoGoogle(String sub, String email, String nome, @org.jspecify.annotations.Nullable String hd) {

	@Override
	public String toString() {
		return "IdentidadeDoGoogle[]";
	}
}
