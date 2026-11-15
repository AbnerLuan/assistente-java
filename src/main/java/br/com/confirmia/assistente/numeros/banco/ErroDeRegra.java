package br.com.confirmia.assistente.numeros.banco;

/** Regra de negócio violada: vira {"detail": detail} com o status (422 ou 409). */
public class ErroDeRegra extends RuntimeException {

	private final int status;

	public ErroDeRegra(int status, String detail) {
		super(detail);
		this.status = status;
	}

	public int status() {
		return status;
	}

	public String detail() {
		return getMessage();
	}
}
