package br.com.confirmia.assistente.numeros;

/** Não deu para ler os grupos do número (Evolution fora do ar, número desconectado ou instância inexistente): vira 502 na rota, nunca 500. O código é o da falha da Evolution, sem corpo nem credencial. */
public class GruposIndisponiveis extends RuntimeException {

	private final String codigo;

	GruposIndisponiveis(String codigo) {
		super(codigo, null, false, false);
		this.codigo = codigo;
	}

	public String codigo() {
		return codigo;
	}
}
