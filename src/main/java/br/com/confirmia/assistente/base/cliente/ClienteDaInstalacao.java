package br.com.confirmia.assistente.base.cliente;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * O cliente da instalação (spec F2, D12): {@code assistente.cliente-da-instalacao}, padrão 1. No PESSOAL é o dono; no ATENDIMENTO, o cliente da
 * operação. É onde correm o pedido sem outra fonte de cliente e a rotina da Central; as demais tarefas de fundo percorrem os clientes ({@link PercursoDosClientes}). A existência e a situação
 * dele são conferidas na subida ({@link ConferenciaDoClienteDaInstalacao}).
 */
@Component
public final class ClienteDaInstalacao {

	public static final String CHAVE = "assistente.cliente-da-instalacao";

	private final IdDoCliente id;

	public ClienteDaInstalacao(Environment ambiente) {
		String valor = ambiente.getProperty(CHAVE, "1").strip();
		try {
			this.id = new IdDoCliente(Long.parseLong(valor));
		}
		catch (IllegalArgumentException invalido) {
			throw new IllegalStateException(CHAVE + " inválida: deve ser o id (positivo) de um cliente");
		}
	}

	public IdDoCliente id() {
		return id;
	}
}
