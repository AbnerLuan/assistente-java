package br.com.confirmia.assistente.nucleo;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * O {@code json.dumps} do Python para texto simples (ensure_ascii, separadores ", " e ": "): como os campos
 * {@code *_json} são gravados no banco e como a paridade os compara.
 */
public final class JsonDoPython {

	private JsonDoPython() {
	}

	public static String lista(List<String> itens) {
		return itens.stream().map(JsonDoPython::texto).collect(Collectors.joining(", ", "[", "]"));
	}

	public static String objeto(Map<String, String> itens) {
		return itens.entrySet()
			.stream()
			.map(e -> texto(e.getKey()) + ": " + texto(e.getValue()))
			.collect(Collectors.joining(", ", "{", "}"));
	}

	static String texto(String valor) {
		var saida = new StringBuilder("\"");
		for (int i = 0; i < valor.length(); i++) {
			char c = valor.charAt(i);
			switch (c) {
				case '"' -> saida.append("\\\"");
				case '\\' -> saida.append("\\\\");
				case '\n' -> saida.append("\\n");
				case '\r' -> saida.append("\\r");
				case '\t' -> saida.append("\\t");
				case '\b' -> saida.append("\\b");
				case '\f' -> saida.append("\\f");
				default -> {
					if (c < ' ' || c > '~') {
						saida.append(String.format("\\u%04x", (int) c));
					}
					else {
						saida.append(c);
					}
				}
			}
		}
		return saida.append('"').toString();
	}
}
