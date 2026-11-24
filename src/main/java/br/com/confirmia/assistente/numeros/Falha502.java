package br.com.confirmia.assistente.numeros;

/** O 502 de falha da Evolution: {@code {"ok": false, "erro": <código>}}, que o painel traduz em texto. */
public record Falha502(boolean ok, String erro) {

	public static Falha502 de(String codigo) {
		return new Falha502(false, codigo);
	}
}
