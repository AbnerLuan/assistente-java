package br.com.confirmia.assistente.base.email;

/** O provedor não aceitou o e-mail. A mensagem nunca leva o destinatário, o corpo nem a chave; {@code temporaria}: 429, 5xx, prazo ou conexão (vale tentar de novo). */
public class FalhaNoEnvio extends RuntimeException {

	private final boolean temporaria;

	public FalhaNoEnvio(String mensagem, boolean temporaria, Throwable causa) {
		super(mensagem, causa);
		this.temporaria = temporaria;
	}

	public FalhaNoEnvio(String mensagem, boolean temporaria) {
		super(mensagem);
		this.temporaria = temporaria;
	}

	public boolean temporaria() {
		return temporaria;
	}
}
