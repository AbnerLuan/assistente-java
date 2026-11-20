package br.com.confirmia.assistente.numeros.evolution;

/** O nome já existe na Evolution ("already in use") ou no bot. Não é {@link ErroEvolution}: vira 409, não 502. */
public class InstanciaJaExiste extends RuntimeException {

	public InstanciaJaExiste() {
		super("Instância já existe", null, false, false);
	}
}
