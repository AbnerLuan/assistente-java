package br.com.confirmia.assistente.central;

/** Mensagem já pronta para o modelo: vira {@code tool_result} com {@code is_error} (central.py:50). */
public class ErroCentral extends RuntimeException {

	public ErroCentral(String mensagem) {
		super(mensagem, null, false, false);
	}

	/** Mesma classe, outra mensagem (a troca do token mantém o erro incerto incerto). */
	ErroCentral comMensagem(String mensagem) {
		return new ErroCentral(mensagem);
	}
}
