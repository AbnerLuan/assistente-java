package br.com.confirmia.assistente.base.cliente;

/**
 * Retirou-se uma conexão sem cliente no contexto e fora de {@link ContextoDoCliente#global}: falha fechada (spec F2, D4). Barulho em vez de lista
 * vazia: uma tarefa sem cliente que lesse zero linhas pararia de responder em silêncio.
 */
public class SemClienteNoContexto extends IllegalStateException {

	private static final long serialVersionUID = 1L;

	public SemClienteNoContexto() {
		super("Sem cliente no contexto: use ContextoDoCliente.executar, global ou propagar ao entregar trabalho a outra thread");
	}
}
