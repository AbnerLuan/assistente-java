package br.com.confirmia.assistente.base.banco;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/** O SQLite do Python não grava texto com surrogate solto: o bind falha e vira o 422 do main.py:247. */
public final class TextoParaBanco {

	private TextoParaBanco() {
	}

	public static void exigirGravavel(String... textos) {
		for (String texto : textos) {
			if (texto != null && PythonTexto.temSurrogateSolto(texto)) {
				throw new ErroHttp(422, "texto com caractere inválido (surrogate)");
			}
		}
	}
}
