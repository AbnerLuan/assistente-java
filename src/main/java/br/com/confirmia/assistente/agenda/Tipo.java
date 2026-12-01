package br.com.confirmia.assistente.agenda;

/** O tipo de um recurso da agenda ({@code agenda_recurso.tipo}). */
public enum Tipo {
	PROFISSIONAL("profissional"), SALA("sala"), EQUIPAMENTO("equipamento");

	private final String valor;

	Tipo(String valor) {
		this.valor = valor;
	}

	public String valor() {
		return valor;
	}

	public static Tipo de(String valor) {
		for (Tipo t : values()) {
			if (t.valor.equals(valor)) {
				return t;
			}
		}
		throw new IllegalArgumentException("tipo de recurso desconhecido");
	}
}
