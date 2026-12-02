package br.com.confirmia.assistente.agenda;

/** A situação de uma entrada da lista de espera ({@code agenda_espera.situacao}, AG6). */
public enum SituacaoDaEspera {
	ATIVA("ativa"), OFERTADA("ofertada"), ATENDIDA("atendida"), EXPIRADA("expirada"), SAIU("saiu");

	private final String valor;

	SituacaoDaEspera(String valor) {
		this.valor = valor;
	}

	public String valor() {
		return valor;
	}

	/** A entrada ainda espera (ativa) ou já tem uma oferta aberta: a que o índice único limita a uma por conversa e serviço. */
	public boolean aberta() {
		return this == ATIVA || this == OFERTADA;
	}

	public static SituacaoDaEspera de(String valor) {
		for (SituacaoDaEspera s : values()) {
			if (s.valor.equals(valor)) {
				return s;
			}
		}
		throw new IllegalArgumentException("situação da espera desconhecida");
	}
}
