package br.com.confirmia.assistente.agentes;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** O repr() do Python para os valores dos testes da spec 11b (None, True, int, float, str, list, dict). */
final class PyRepr {

	private PyRepr() {
	}

	static String repr(Object v) {
		if (v == null) {
			return "None";
		}
		if (v instanceof Boolean b) {
			return b ? "True" : "False";
		}
		if (v instanceof Integer || v instanceof Long || v instanceof BigInteger) {
			return v.toString();
		}
		if (v instanceof Double d) {
			return d == Math.rint(d) && Math.abs(d) < 1e16 ? String.valueOf(d.longValue()) + ".0" : d.toString();
		}
		if (v instanceof String s) {
			return texto(s);
		}
		if (v instanceof List<?> l) {
			return l.stream().map(PyRepr::repr).collect(Collectors.joining(", ", "[", "]"));
		}
		if (v instanceof Map<?, ?> m) {
			return m.entrySet().stream().map(e -> repr(e.getKey()) + ": " + repr(e.getValue()))
				.collect(Collectors.joining(", ", "{", "}"));
		}
		throw new IllegalArgumentException("sem repr para " + v.getClass());
	}

	private static String texto(String s) {
		char aspas = s.contains("'") && !s.contains("\"") ? '"' : '\'';
		var sb = new StringBuilder().append(aspas);
		s.codePoints().forEach(c -> {
			if (c == '\\') {
				sb.append("\\\\");
			}
			else if (c == '\n') {
				sb.append("\\n");
			}
			else if (c == '\r') {
				sb.append("\\r");
			}
			else if (c == '\t') {
				sb.append("\\t");
			}
			else if (c == aspas) {
				sb.append('\\').appendCodePoint(c);
			}
			else if (c < 0x20 || c == 0x7f) {
				sb.append(String.format("\\x%02x", c));
			}
			else {
				sb.appendCodePoint(c);
			}
		});
		return sb.append(aspas).toString();
	}
}
