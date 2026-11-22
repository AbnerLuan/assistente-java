package br.com.confirmia.assistente.atendimento.assistente;

/** A recusa que a rota devolve como HTTP (status e texto fixo): nunca a pergunta, a resposta nem a saída das ferramentas. */
public class ErroDaAssistente extends RuntimeException {

	private final int status;
	private final String texto;

	public ErroDaAssistente(int status, String texto) {
		super(texto, null, false, false);
		this.status = status;
		this.texto = texto;
	}

	public int status() {
		return status;
	}

	public String texto() {
		return texto;
	}
}
