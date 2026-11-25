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

	/**
	 * O texto do WhatsApp sem U+0000: o webhook nunca falha para a Evolution, então o NUL sai (em vez de 422) no ponto único onde o texto
	 * da mensagem vira entrada do módulo, depois que os comandos já o leram cru.
	 */
	public static String semNul(String texto) {
		return texto != null && texto.indexOf(0) >= 0 ? texto.replace(String.valueOf((char) 0), "") : texto;
	}

	public static void exigirSemNul(String texto) {
		if (texto.indexOf(0) >= 0) {
			throw new ErroHttp(422, "texto com caractere inválido (NUL)");
		}
	}
}
