package br.com.confirmia.assistente.agenda;

/** Quem fez: a IA, o painel, o grupo da equipe ou o sistema (tarefa periódica). O compromisso só nasce de IA, painel ou grupo. */
public enum Origem {
	IA("ia"), PAINEL("painel"), GRUPO("grupo"), SISTEMA("sistema");

	private final String valor;

	Origem(String valor) {
		this.valor = valor;
	}

	public String valor() {
		return valor;
	}

	/** A origem é da equipe (painel ou grupo): marca fora das regras de oferta (DA10). */
	public boolean daEquipe() {
		return this == PAINEL || this == GRUPO;
	}

	public static Origem de(String valor) {
		for (Origem o : values()) {
			if (o.valor.equals(valor)) {
				return o;
			}
		}
		throw new IllegalArgumentException("origem desconhecida");
	}
}
