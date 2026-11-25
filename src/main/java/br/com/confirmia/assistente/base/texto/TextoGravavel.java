package br.com.confirmia.assistente.base.texto;

import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Texto com surrogate solto não é texto válido: o contrato manda o 422 (main.py:247 do Python, onde o bind do SQLite falhava). O PostgreSQL não
 * recusaria (o driver troca o surrogate por ?), então a recusa é daqui, antes de gravar. O NUL o PostgreSQL não grava em texto: mesmo 422
 * (decisão do dono, 2026-11-24).
 */
public final class TextoGravavel {

	private TextoGravavel() {
	}

	public static void exigirGravavel(String... textos) {
		for (String texto : textos) {
			if (texto == null) {
				continue;
			}
			if (PythonTexto.temSurrogateSolto(texto)) {
				throw new ErroHttp(422, "texto com caractere inválido (surrogate)");
			}
			exigirSemNul(texto);
		}
	}

	public static void exigirSemNul(String texto) {
		if (texto.indexOf(0) >= 0) {
			throw new ErroHttp(422, "texto com caractere inválido (NUL)");
		}
	}
}
