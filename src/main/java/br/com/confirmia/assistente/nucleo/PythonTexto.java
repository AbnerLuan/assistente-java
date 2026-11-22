package br.com.confirmia.assistente.nucleo;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Pedaços da biblioteca de texto do Python que a API reproduz byte a byte (strip, casefold, repr, len). */
public final class PythonTexto {

	private PythonTexto() {
	}

	/** O {@code str.isspace} do Python: o que o {@code str.strip()} tira (inclui U+001C a U+001F, NEL e os espaços Unicode). */
	public static boolean espaco(int c) {
		return (c >= 0x09 && c <= 0x0D) || (c >= 0x1C && c <= 0x20) || c == 0x85 || c == 0xA0 || c == 0x1680
				|| (c >= 0x2000 && c <= 0x200A) || c == 0x2028 || c == 0x2029 || c == 0x202F || c == 0x205F
				|| c == 0x3000;
	}

	/** O {@code str.strip()}. Diferente do strip_whitespace do pydantic ({@link Pydantic#strip}): este tira U+001C a U+001F. */
	public static String strip(String texto) {
		int inicio = 0;
		int fim = texto.length();
		while (inicio < fim && espaco(texto.charAt(inicio))) {
			inicio++;
		}
		while (fim > inicio && espaco(texto.charAt(fim - 1))) {
			fim--;
		}
		return texto.substring(inicio, fim);
	}

	/** O {@code str.splitlines()}: quebra em LF, CR, CRLF, VT, FF, U+001C a U+001E, NEL, U+2028 e U+2029 (sem o terminador). */
	public static List<String> linhas(String texto) {
		var saida = new java.util.ArrayList<String>();
		int inicio = 0;
		int n = texto.length();
		int i = 0;
		while (i < n) {
			char c = texto.charAt(i);
			boolean quebra = c == '\n' || c == '\r' || c == 0x0B || c == 0x0C || (c >= 0x1C && c <= 0x1E) || c == 0x85
					|| c == 0x2028 || c == 0x2029;
			if (!quebra) {
				i++;
				continue;
			}
			saida.add(texto.substring(inicio, i));
			if (c == '\r' && i + 1 < n && texto.charAt(i + 1) == '\n') {
				i++;
			}
			i++;
			inicio = i;
		}
		if (inicio < n) {
			saida.add(texto.substring(inicio));
		}
		return saida;
	}

	/** O {@code whatsapp.recuar_linhas}: as linhas não vazias unidas por quebra e dois espaços (nenhuma fica na margem). */
	public static String recuarLinhas(String texto) {
		return linhas(texto).stream().filter(l -> !strip(l).isEmpty()).collect(Collectors.joining("\n  "));
	}

	/** {@code c.isspace() or not c.isprintable()} do Python. */
	public static boolean espacoOuNaoImprimivel(int c) {
		return espaco(c) || !imprimivel(c);
	}

	/** O {@code str.rstrip()}. */
	public static String rstrip(String texto) {
		int fim = texto.length();
		while (fim > 0 && espaco(texto.charAt(fim - 1))) {
			fim--;
		}
		return texto.substring(0, fim);
	}

	/** O {@code " ".join(texto.split())}: as palavras separadas por espaço do Python, unidas por um espaço. */
	public static String umaLinha(String texto) {
		var palavras = new java.util.ArrayList<String>();
		var atual = new StringBuilder();
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			if (espaco(c)) {
				if (!atual.isEmpty()) {
					palavras.add(atual.toString());
					atual.setLength(0);
				}
			}
			else {
				atual.appendCodePoint(c);
			}
		}
		if (!atual.isEmpty()) {
			palavras.add(atual.toString());
		}
		return String.join(" ", palavras);
	}

	/** A comparação de {@code str} do Python: por ponto de código (o {@code compareTo} do Java compara unidades UTF-16). */
	public static int compararPorPontoDeCodigo(String a, String b) {
		int i = 0;
		int j = 0;
		while (i < a.length() && j < b.length()) {
			int x = a.codePointAt(i);
			int y = b.codePointAt(j);
			if (x != y) {
				return Integer.compare(x, y);
			}
			i += Character.charCount(x);
			j += Character.charCount(y);
		}
		return Integer.compare(a.length() - i, b.length() - j);
	}

	/** O {@code len()} do Python: pontos de código, não unidades UTF-16. */
	public static int tamanho(String texto) {
		return texto.codePointCount(0, texto.length());
	}

	/** Aproxima o {@code str.casefold()}: maiúscula e depois minúscula (ß vira ss, o sinal de Kelvin vira k). */
	public static String casefold(String texto) {
		return texto.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
	}

	/** Surrogate sem par: o SQLite do Python não o grava (UnicodeEncodeError). */
	public static boolean temSurrogateSolto(String texto) {
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (Character.isHighSurrogate(c) && i + 1 < texto.length() && Character.isLowSurrogate(texto.charAt(i + 1))) {
				i++;
			}
			else if (Character.isSurrogate(c)) {
				return true;
			}
		}
		return false;
	}

	/** O {@code repr()} de uma lista de str do Python: {@code ['a', 'b']}. */
	public static String reprDaLista(List<String> itens) {
		return itens.stream().map(PythonTexto::repr).collect(Collectors.joining(", ", "[", "]"));
	}

	/** O {@code repr()} de um str: aspas simples (duplas se só há simples dentro) e escapes dos não imprimíveis. */
	public static String repr(String texto) {
		char aspa = texto.indexOf('\'') >= 0 && texto.indexOf('"') < 0 ? '"' : '\'';
		var saida = new StringBuilder().append(aspa);
		texto.codePoints().forEach(c -> {
			if (c == aspa || c == '\\') {
				saida.append('\\').appendCodePoint(c);
			}
			else if (c == '\n') {
				saida.append("\\n");
			}
			else if (c == '\r') {
				saida.append("\\r");
			}
			else if (c == '\t') {
				saida.append("\\t");
			}
			else if (c < 0x20 || c == 0x7F || (c >= 0x80 && !imprimivel(c))) {
				saida.append(c <= 0xFF ? String.format("\\x%02x", c)
						: c <= 0xFFFF ? String.format("\\u%04x", c) : String.format("\\U%08x", c));
			}
			else {
				saida.appendCodePoint(c);
			}
		});
		return saida.append(aspa).toString();
	}

	/** O {@code str.isprintable} de um caractere: fora das categorias Cc, Cf, Cs, Co, Cn, Zl, Zp e Zs (o espaço comum vale). */
	private static boolean imprimivel(int c) {
		return switch (Character.getType(c)) {
			case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
					Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SPACE_SEPARATOR -> false;
			default -> true;
		};
	}
}
