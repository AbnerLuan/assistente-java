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
			return flutuante(d);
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

	/** repr(float): menor representacao que volta ao mesmo valor; cientifica se expoente < -4 ou >= 16. */
	private static String flutuante(double d) {
		if (Double.isNaN(d)) {
			return "nan";
		}
		if (Double.isInfinite(d)) {
			return d > 0 ? "inf" : "-inf";
		}
		if (d == 0) {
			return 1 / d < 0 ? "-0.0" : "0.0";
		}
		var bd = new java.math.BigDecimal(Double.toString(Math.abs(d))).stripTrailingZeros();
		String digitos = bd.unscaledValue().toString();
		int exp = digitos.length() - bd.scale() - 1;
		String sinal = d < 0 ? "-" : "";
		if (exp < -4 || exp >= 16) {
			String mant = digitos.length() == 1 ? digitos : digitos.charAt(0) + "." + digitos.substring(1);
			return sinal + mant + "e" + (exp < 0 ? "-" : "+") + String.format("%02d", Math.abs(exp));
		}
		String plano = bd.toPlainString();
		return sinal + (plano.contains(".") ? plano : plano + ".0");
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
