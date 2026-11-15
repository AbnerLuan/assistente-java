package br.com.confirmia.assistente.numeros.banco;

/** A FK de conversa recusou o DELETE do número. */
public class NumeroComConversas extends RuntimeException {

	public NumeroComConversas(Throwable causa) {
		super("O número ganhou conversas durante a exclusão", causa);
	}
}
