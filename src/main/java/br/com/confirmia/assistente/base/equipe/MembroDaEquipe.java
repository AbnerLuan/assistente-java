package br.com.confirmia.assistente.base.equipe;

import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;

/**
 * Um membro da equipe Deu Retorno ({@code equipe.membro}, spec F4, D4). {@code senhaHash} só vem preenchido nas leituras para conferir a senha; o
 * {@code toString} nunca o mostra.
 */
public record MembroDaEquipe(long id, String login, String nome, PapelDaEquipe papel, boolean ativo, long versaoSessao, boolean trocarSenha,
		String senhaHash) {

	@Override
	public String toString() {
		return "MembroDaEquipe[id=" + id + ", papel=" + papel + ", ativo=" + ativo + "]";
	}
}
