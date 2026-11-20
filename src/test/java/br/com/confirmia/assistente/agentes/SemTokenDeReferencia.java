package br.com.confirmia.assistente.agentes;

import java.util.LinkedHashSet;

/**
 * O oráculo da troca do token: o {@code _trocar_segredo} e o {@code _sem_token} do central.py (:58-88) portados literalmente,
 * só para os testes calcularem o texto esperado de um eco qualquer. Tokens de teste são ASCII (o httpx do Python nem monta um
 * cabeçalho com não-ASCII).
 */
final class SemTokenDeReferencia {

	private SemTokenDeReferencia() {
	}

	static String trocarSegredo(String texto, String segredo) {
		if (segredo.length() < 8) {
			return texto.replace(segredo, "[token]");
		}
		String cabeca = segredo.substring(0, 8);
		var partes = new StringBuilder();
		int i = 0;
		int j;
		while ((j = texto.indexOf(cabeca, i)) >= 0) {
			int k = 8;
			while (k < segredo.length() && j + k < texto.length() && texto.charAt(j + k) == segredo.charAt(k)) {
				k++;
			}
			partes.append(texto, i, j).append("[token]");
			i = j + k;
		}
		partes.append(texto.substring(i));
		return partes.toString();
	}

	static String semToken(String texto, String token) {
		if (token.isEmpty()) {
			return texto;
		}
		var formas = new LinkedHashSet<String>();
		formas.add(jsonSemAspas(token, true));
		formas.add(jsonSemAspas(token, false));
		formas.add(token);
		for (String forma : formas) {
			texto = trocarSegredo(texto, forma);
		}
		return texto;
	}

	/** {@code json.dumps(token)[1:-1]}, com ou sem ensure_ascii. */
	static String jsonSemAspas(String s, boolean asciiSo) {
		var b = new StringBuilder();
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
				case '"' -> b.append("\\\"");
				case '\\' -> b.append("\\\\");
				case '\n' -> b.append("\\n");
				case '\r' -> b.append("\\r");
				case '\t' -> b.append("\\t");
				case '\b' -> b.append("\\b");
				case '\f' -> b.append("\\f");
				default -> {
					if (c < 0x20 || (asciiSo && c > 0x7f)) {
						b.append(String.format("\\u%04x", (int) c));
					}
					else {
						b.append(c);
					}
				}
			}
		}
		return b.toString();
	}
}
