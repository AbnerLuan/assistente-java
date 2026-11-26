package br.com.confirmia.assistente.base.equipe;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.cliente.ModoDeAcesso;

/** Um acesso da equipe a um cliente ({@code equipe.acesso}, spec F4, D9): quem, onde, em que modo e até quando. */
public record AcessoDaEquipe(long id, long membroId, long clienteId, ModoDeAcesso modo, @Nullable String motivo, Instant abertoEm, Instant expiraEm,
		@Nullable Instant encerradoEm) {

	/** Vale agora: não foi encerrado e a validade não passou. */
	public boolean vigenteEm(Instant agora) {
		return encerradoEm == null && agora.isBefore(expiraEm);
	}
}
