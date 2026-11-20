package br.com.confirmia.assistente.nucleo;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Pedaços da biblioteca de texto do Python que a API reproduz byte a byte (strip, casefold, repr, len). */
public final class PythonTexto {

	private PythonTexto() {
	}

	/** O {@code str.isspace} do Python: o que o {@code str.strip()} tira (inclui U+001C a U+001F, NEL e os espaços Unicode). */
	static boolean espaco(int c) {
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
