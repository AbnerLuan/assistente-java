package br.com.confirmia.assistente.atendimento.envios;

/** Recusa de uma operação do envio em massa; o {@code codigo} é o que a rota devolve (nunca texto do lote). */
public class ErroEnvio extends RuntimeException {

	private final String codigo;
	private final int status;

	public ErroEnvio(String codigo, int status) {
		super(codigo, null, false, false);
		this.codigo = codigo;
		this.status = status;
	}

	public ErroEnvio(String codigo) {
		this(codigo, 409);
	}

	public String codigo() {
		return codigo;
	}

	public int status() {
		return status;
	}
}
