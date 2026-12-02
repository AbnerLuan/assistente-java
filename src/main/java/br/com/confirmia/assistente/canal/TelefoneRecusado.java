package br.com.confirmia.assistente.canal;

/**
 * A Evolution recusou o telefone ao verificar o WhatsApp (400 ou 422: número malformado). É problema do telefone, não da Evolution nem do número do cliente: quem chama não deve contar a
 * recusa como falha do número. O telefone não vai na mensagem.
 */
public final class TelefoneRecusado extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public TelefoneRecusado(int status) {
		super("a Evolution recusou o telefone (" + status + ")");
	}
}
