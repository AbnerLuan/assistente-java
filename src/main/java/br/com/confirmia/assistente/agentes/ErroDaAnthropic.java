package br.com.confirmia.assistente.agentes;

/**
 * O erro final de uma chamada à Anthropic (4xx sem retentativa ou as retentativas esgotadas). Leva só o status e o tipo do erro:
 * nunca o corpo do pedido, a chave nem o corpo da resposta (D14, garantia 5).
 */
public class ErroDaAnthropic extends RuntimeException {

	private final int status;
	private final String tipo;

	public ErroDaAnthropic(int status, String tipo) {
		super("Anthropic respondeu com erro: status " + status + ", tipo " + tipo);
		this.status = status;
		this.tipo = tipo;
	}

	public int status() {
		return status;
	}

	public String tipo() {
		return tipo;
	}
}
