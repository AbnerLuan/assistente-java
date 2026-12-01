package br.com.confirmia.assistente.agenda;

/** O período do dia que o contato prefere, na hora local da agenda: manhã (antes das 12h), tarde (12h às 18h) e noite (18h em diante). */
public enum Periodo {
	MANHA(0, 12), TARDE(12, 18), NOITE(18, 24);

	private final int de;
	private final int ate;

	Periodo(int de, int ate) {
		this.de = de;
		this.ate = ate;
	}

	public boolean contem(int horaLocal) {
		return horaLocal >= de && horaLocal < ate;
	}
}
