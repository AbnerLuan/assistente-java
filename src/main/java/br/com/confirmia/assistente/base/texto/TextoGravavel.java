package br.com.confirmia.assistente.base.texto;

import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Texto com surrogate solto não é texto válido: o contrato manda o 422 (main.py:247 do Python, onde o bind do SQLite falhava). O PostgreSQL não
 * recusaria (o driver troca o surrogate por ?), então a recusa é daqui, antes de gravar.
 */
public final class TextoGravavel {

	private TextoGravavel() {
	}

	public static void exigirGravavel(String... textos) {
		for (String texto : textos) {
			if (texto != null && PythonTexto.temSurrogateSolto(texto)) {
				throw new ErroHttp(422, "texto com caractere inválido (surrogate)");
			}
		}
	}
}
