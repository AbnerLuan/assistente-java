package br.com.confirmia.assistente.base.cliente;

/** O cliente (tenant) de uma instalação: o {@code cliente.id} do banco (spec F2, D12). Sempre positivo. */
public record IdDoCliente(long valor) {

	public IdDoCliente {
		if (valor <= 0) {
			throw new IllegalArgumentException("O id do cliente deve ser positivo");
		}
	}

	@Override
	public String toString() {
		return Long.toString(valor);
	}
}
