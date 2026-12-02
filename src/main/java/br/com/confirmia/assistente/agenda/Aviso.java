package br.com.confirmia.assistente.agenda;

/** O que a prévia avisa da equipe (DAG3.4): a equipe pode marcar com aviso (DA10); só o conflito pede encaixe. */
public enum Aviso {
	FORA_DO_EXPEDIENTE("fora_do_expediente"), EM_BLOQUEIO("em_bloqueio"), FORA_DO_EXPEDIENTE_DE_QUEM_ATENDE("fora_do_expediente_de_quem_atende");

	private final String valor;

	Aviso(String valor) {
		this.valor = valor;
	}

	public String valor() {
		return valor;
	}
}
