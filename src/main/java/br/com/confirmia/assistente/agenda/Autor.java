package br.com.confirmia.assistente.agenda;

import org.jspecify.annotations.Nullable;

/** Quem fez a ação: a origem e, no painel, o id do usuário (nulo na IA, no grupo e no sistema: nunca telefone nem nome de participante, DA13). */
public record Autor(Origem origem, @Nullable Long usuarioId) {

	public static Autor ia() {
		return new Autor(Origem.IA, null);
	}

	public static Autor painel(long usuarioId) {
		return new Autor(Origem.PAINEL, usuarioId);
	}

	public static Autor grupo() {
		return new Autor(Origem.GRUPO, null);
	}

	public static Autor sistema() {
		return new Autor(Origem.SISTEMA, null);
	}
}
