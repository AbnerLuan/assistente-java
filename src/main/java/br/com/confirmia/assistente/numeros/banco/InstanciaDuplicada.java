package br.com.confirmia.assistente.numeros.banco;

/** UNIQUE de numero.instancia recusou o INSERT. */
public class InstanciaDuplicada extends RuntimeException {

	public InstanciaDuplicada(Throwable causa) {
		super("Conexão já cadastrada", causa);
	}
}
