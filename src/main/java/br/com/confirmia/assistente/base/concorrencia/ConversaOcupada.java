package br.com.confirmia.assistente.base.concorrencia;

/** A espera máxima pelo lock da conversa acabou: ninguém ficou com a vaga (locks.Ocupado do Python). */
public class ConversaOcupada extends RuntimeException {

	public ConversaOcupada(String mensagem) {
		super(mensagem);
	}
}
