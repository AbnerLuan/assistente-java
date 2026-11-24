package br.com.confirmia.assistente.central;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.json.ReprDeFloat;
import tools.jackson.databind.JsonNode;

/**
 * Os valores JSON como o Python os vê (Map, List, String, BigInteger, Double, Boolean, null): o {@code str}, o {@code repr} e o
 * {@code json.dumps} do que o modelo manda e do que a Central devolve. Os textos de erro e a assinatura das escritas dependem
 * disso byte a byte.
 */
final class PyValor {

	private static final int LIMITE_DE_DIGITOS = 4300;

	/** Falha ao montar o corpo do pedido: o nome é o da exceção do Python, que vai ao log. */
	static final class ErroDeCorpo extends RuntimeException {

		final String nomePython;

		ErroDeCorpo(String nomePython, String mensagem) {
			super(mensagem, null, false, false);
			this.nomePython = nomePython;
		}
	}

	private PyValor() {
	}

	static Object de(JsonNode no) {
		if (no == null || no.isNull() || no.isMissingNode()) {
			return null;
		}
		if (no.isBoolean()) {
			return no.booleanValue();
		}
		if (no.isString()) {
			return no.asString();
		}
		if (no.isIntegralNumber()) {
			return no.bigIntegerValue();
		}
		if (no.isNumber()) {
			return no.doubleValue();
		}
		if (no.isArray()) {
			var lista = new ArrayList<Object>();
			no.forEach(item -> lista.add(de(item)));
			return lista;
		}
		var mapa = new LinkedHashMap<String, Object>();
		for (var campo : no.properties()) {
			mapa.put(campo.getKey(), de(campo.getValue()));
		}
		return mapa;
	}

	/** O {@code repr()} do Python. */
	static String repr(Object valor) {
		var saida = new StringBuilder();
		repr(valor, saida);
		return saida.toString();
	}

	static String repr(JsonNode valor) {
		return repr(de(valor));
	}

	/** O {@code str()}: o texto cru para str, o repr para o resto. */
	static String str(Object valor) {
		return valor instanceof String texto ? texto : repr(valor);
	}

	static String str(JsonNode valor) {
		return str(de(valor));
	}

	@SuppressWarnings("unchecked")
	private static void repr(Object valor, StringBuilder saida) {
		if (valor == null) {
			saida.append("None");
		}
		else if (valor instanceof Boolean b) {
			saida.append(b ? "True" : "False");
		}
		else if (valor instanceof String texto) {
			saida.append(PythonTexto.repr(texto));
		}
		else if (valor instanceof BigInteger inteiro) {
			saida.append(inteiroComoTexto(inteiro));
		}
		else if (valor instanceof Double real) {
			saida.append(real.isNaN() ? "nan" : real.isInfinite() ? (real > 0 ? "inf" : "-inf") : ReprDeFloat.repr(real));
		}
		else if (valor instanceof List<?> itens) {
			saida.append('[');
			for (int i = 0; i < itens.size(); i++) {
				if (i > 0) {
					saida.append(", ");
				}
				repr(itens.get(i), saida);
			}
			saida.append(']');
		}
		else if (valor instanceof Map<?, ?> mapa) {
			saida.append('{');
			boolean primeiro = true;
			for (var campo : ((Map<String, Object>) mapa).entrySet()) {
				if (!primeiro) {
					saida.append(", ");
				}
				primeiro = false;
				saida.append(PythonTexto.repr(campo.getKey())).append(": ");
				repr(campo.getValue(), saida);
			}
			saida.append('}');
		}
		else {
			saida.append(valor);
		}
	}

	/** O {@code str(int)} do Python 3.13: acima de 4300 dígitos é ValueError. */
	static String inteiroComoTexto(BigInteger inteiro) {
		String texto = inteiro.toString();
		int digitos = texto.length() - (inteiro.signum() < 0 ? 1 : 0);
		if (digitos > LIMITE_DE_DIGITOS) {
			throw new IllegalArgumentException("Exceeds the limit (" + LIMITE_DE_DIGITOS
					+ " digits) for integer string conversion: value has " + digitos
					+ " digits; use sys.set_int_max_str_digits() to increase the limit");
		}
		return texto;
	}

	// --- helpers de central.py (:213-222) ---

	static String texto(Object valor) {
		return valor instanceof String s ? PythonTexto.strip(s) : "";
	}

	static List<?> lista(Object valor) {
		return valor instanceof List<?> l ? l : List.of();
	}

	static List<String> nomes(Object itens) {
		var saida = new ArrayList<String>();
		for (Object item : lista(itens)) {
			if (!texto(item).isEmpty()) {
				saida.add(texto(item));
			}
		}
		return saida;
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> mapa(Object valor) {
		return valor instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
	}

	/** Inteiro, não booleano: o {@code isinstance(id, int) and not isinstance(id, bool)}. */
	static boolean ehInt(Object valor) {
		return valor instanceof BigInteger;
	}

	// --- json.dumps ---

	static final Comparator<String> POR_PONTO_DE_CODIGO = (a, b) -> {
		int i = 0;
		int j = 0;
		while (i < a.length() && j < b.length()) {
			int ca = a.codePointAt(i);
			int cb = b.codePointAt(j);
			if (ca != cb) {
				return Integer.compare(ca, cb);
			}
			i += Character.charCount(ca);
			j += Character.charCount(cb);
		}
		return Integer.compare(a.length() - i, b.length() - j);
	};

	/** O {@code json.dumps} com os separadores dados; {@code allowNan} falso levanta como o Python. */
	static String dumps(Object valor, boolean soAscii, String separadorDeItem, String separadorDeChave, boolean ordenar,
			boolean permitirNan) {
		var saida = new StringBuilder();
		escrever(saida, valor, soAscii, separadorDeItem, separadorDeChave, ordenar, permitirNan);
		return saida.toString();
	}

	@SuppressWarnings("unchecked")
	private static void escrever(StringBuilder saida, Object valor, boolean soAscii, String sepItem, String sepChave, boolean ordenar,
			boolean permitirNan) {
		if (valor == null) {
			saida.append("null");
		}
		else if (valor instanceof String texto) {
			aspas(saida, texto, soAscii);
		}
		else if (valor instanceof Boolean b) {
			saida.append(b ? "true" : "false");
		}
		else if (valor instanceof BigInteger inteiro) {
			saida.append(inteiroComoTexto(inteiro));
		}
		else if (valor instanceof Double d) {
			if (d.isNaN() || d.isInfinite()) {
				if (!permitirNan) {
					throw new ErroDeCorpo("ValueError", "Out of range float values are not JSON compliant: "
							+ (d.isNaN() ? "nan" : d > 0 ? "inf" : "-inf"));
				}
				saida.append(d.isNaN() ? "NaN" : d > 0 ? "Infinity" : "-Infinity");
			}
			else {
				saida.append(ReprDeFloat.repr(d));
			}
		}
		else if (valor instanceof List<?> itens) {
			saida.append('[');
			for (int i = 0; i < itens.size(); i++) {
				if (i > 0) {
					saida.append(sepItem);
				}
				escrever(saida, itens.get(i), soAscii, sepItem, sepChave, ordenar, permitirNan);
			}
			saida.append(']');
		}
		else if (valor instanceof Map<?, ?> mapa) {
			var chaves = new ArrayList<>(((Map<String, Object>) mapa).keySet());
			if (ordenar) {
				chaves.sort(POR_PONTO_DE_CODIGO);
			}
			saida.append('{');
			boolean primeiro = true;
			for (String chave : chaves) {
				if (!primeiro) {
					saida.append(sepItem);
				}
				primeiro = false;
				aspas(saida, chave, soAscii);
				saida.append(sepChave);
				escrever(saida, ((Map<String, Object>) mapa).get(chave), soAscii, sepItem, sepChave, ordenar, permitirNan);
			}
			saida.append('}');
		}
		else {
			aspas(saida, String.valueOf(valor), soAscii);
		}
	}

	private static void aspas(StringBuilder saida, String texto, boolean soAscii) {
		saida.append('"');
		for (int k = 0; k < texto.length(); k++) {
			char c = texto.charAt(k);
			switch (c) {
				case '"' -> saida.append("\\\"");
				case '\\' -> saida.append("\\\\");
				case '\n' -> saida.append("\\n");
				case '\r' -> saida.append("\\r");
				case '\t' -> saida.append("\\t");
				case '\b' -> saida.append("\\b");
				case '\f' -> saida.append("\\f");
				default -> {
					if (c < ' ' || (soAscii && c > '~')) {
						saida.append(String.format("\\u%04x", (int) c));
					}
					else {
						saida.append(c);
					}
				}
			}
		}
		saida.append('"');
	}
}
