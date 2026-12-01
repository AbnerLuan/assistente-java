package br.com.confirmia.assistente.agenda;

/** A situação de um compromisso ({@code agenda_compromisso.situacao}). */
public enum Situacao {
	PENDENTE("pendente"), MARCADO("marcado"), CONFIRMADO("confirmado"), ATENDIDO("atendido"), FALTOU("faltou"), CANCELADO("cancelado");

	private final String valor;

	Situacao(String valor) {
		this.valor = valor;
	}

	public String valor() {
		return valor;
	}

	/** Só estas situações ocupam recurso (têm linha em {@code agenda_ocupacao}). */
	public boolean ocupa() {
		return this != CANCELADO;
	}

	public static Situacao de(String valor) {
		for (Situacao s : values()) {
			if (s.valor.equals(valor)) {
				return s;
			}
		}
		throw new IllegalArgumentException("situação desconhecida");
	}
}
