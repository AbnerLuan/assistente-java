package br.com.confirmia.assistente.central;

import java.util.LinkedHashSet;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;

/** Nada que volta ao modelo leva o token da Central (central.py:58-88, garantia 5). */
final class SemToken {

	private static final int PREFIXO_MINIMO = 8;

	private SemToken() {
	}

	/** Troca o segredo e qualquer pedaço inicial dele com 8 ou mais caracteres: um erro pode trazer o token truncado. */
	static String trocarSegredo(String texto, String segredo) {
		if (segredo.length() < PREFIXO_MINIMO) {
			return texto.replace(segredo, "[token]");
		}
		String cabeca = segredo.substring(0, PREFIXO_MINIMO);
		var partes = new StringBuilder();
		int i = 0;
		int j;
		while ((j = texto.indexOf(cabeca, i)) >= 0) {
			int k = PREFIXO_MINIMO;
			while (k < segredo.length() && j + k < texto.length() && texto.charAt(j + k) == segredo.charAt(k)) {
				k++;
			}
			partes.append(texto, i, j).append("[token]");
			i = j + k;
		}
		partes.append(texto, i, texto.length());
		return partes.toString();
	}

	/** As formas escapadas vão primeiro: começam igual à literal. */
	static String trocar(String texto, String token) {
		if (token == null || token.isEmpty()) {
			return texto;
		}
		var formas = new LinkedHashSet<String>();
		formas.add(semAspas(JsonDoPythonLido.dumps(token, true)));
		formas.add(semAspas(JsonDoPythonLido.dumps(token, false)));
		formas.add(token);
		for (String forma : formas) {
			texto = trocarSegredo(texto, forma);
		}
		return texto;
	}

	private static String semAspas(String json) {
		return json.substring(1, json.length() - 1);
	}
}
