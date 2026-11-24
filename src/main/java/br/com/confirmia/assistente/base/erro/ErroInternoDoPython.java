package br.com.confirmia.assistente.base.erro;

/**
 * Onde o Python estoura uma exceção que o FastAPI não trata (OverflowError de data, JSON gravado ilegível, valor não hashável), a
 * resposta é 500 {@code Internal Server Error} em texto puro. Sem pilha e sem mensagem: o corpo nunca leva dado do banco.
 */
public class ErroInternoDoPython extends RuntimeException {

	public ErroInternoDoPython(String motivo) {
		super(motivo, null, false, false);
	}
}
