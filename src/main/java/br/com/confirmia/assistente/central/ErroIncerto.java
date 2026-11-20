package br.com.confirmia.assistente.central;

/** A Central pode ter processado o pedido (timeout, conexão caída, resposta ilegível): central.py:54. */
public class ErroIncerto extends ErroCentral {

	public ErroIncerto(String mensagem) {
		super(mensagem);
	}

	@Override
	ErroCentral comMensagem(String mensagem) {
		return new ErroIncerto(mensagem);
	}
}
