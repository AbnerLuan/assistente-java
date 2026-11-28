package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

/**
 * O Asaas não fez o que se pediu (spec A, D13): {@code temporaria} para prazo, conexão, {@code 429} e {@code 5xx} (vale tentar de novo); permanente para {@code 400} e
 * {@code 401/403}. A mensagem nunca leva a chave, o corpo da resposta nem dado do cliente: só o tipo da falha, o status e os códigos de erro do Asaas.
 */
public class FalhaNoAsaas extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final int status;
	private final boolean temporaria;

	public FalhaNoAsaas(String mensagem, int status, boolean temporaria) {
		super(mensagem);
		this.status = status;
		this.temporaria = temporaria;
	}

	/** O status HTTP do Asaas, ou 0 se nem respondeu. */
	public int status() {
		return status;
	}

	public boolean temporaria() {
		return temporaria;
	}
}
