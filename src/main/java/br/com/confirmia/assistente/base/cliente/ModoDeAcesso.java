package br.com.confirmia.assistente.base.cliente;

/** Como o membro da equipe opera (spec F4, D3 e D11): na própria instalação ({@code PROPRIO}) ou por um acesso a um cliente, só para ver ou para editar (F4b). */
public enum ModoDeAcesso {
	PROPRIO("proprio"), VER("ver"), EDITAR("editar");

	private final String valor;

	ModoDeAcesso(String valor) {
		this.valor = valor;
	}

	/** O texto de {@code equipe.acesso.modo} e do corpo da rota ({@code ver} ou {@code editar}). */
	public String valor() {
		return valor;
	}

	/** O modo de um acesso gravado ({@code ver} ou {@code editar}); o próprio não é acesso. */
	public static ModoDeAcesso doAcesso(String texto) {
		for (ModoDeAcesso modo : new ModoDeAcesso[]{VER, EDITAR}) {
			if (modo.valor.equals(texto)) {
				return modo;
			}
		}
		throw new IllegalArgumentException("Modo de acesso desconhecido");
	}
}
