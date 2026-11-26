package br.com.confirmia.assistente.base.cliente;

/** O papel de um membro da equipe Deu Retorno (spec F4, D4): o {@code dono} entra só com a senha e emite o passe entre painéis; no resto os dois podem o mesmo. */
public enum PapelDaEquipe {
	DONO("dono"), EQUIPE("equipe");

	private final String valor;

	PapelDaEquipe(String valor) {
		this.valor = valor;
	}

	/** O texto gravado em {@code equipe.membro.papel}. */
	public String valor() {
		return valor;
	}

	public static PapelDaEquipe deValor(String texto) {
		for (PapelDaEquipe papel : values()) {
			if (papel.valor.equals(texto)) {
				return papel;
			}
		}
		throw new IllegalArgumentException("Papel da equipe desconhecido");
	}
}
