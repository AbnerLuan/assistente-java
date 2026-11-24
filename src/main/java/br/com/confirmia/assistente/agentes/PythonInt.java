package br.com.confirmia.assistente.agentes;

import java.math.BigDecimal;
import java.math.BigInteger;

import br.com.confirmia.assistente.base.texto.PythonTexto;
import tools.jackson.databind.JsonNode;

/**
 * O {@code int(x)} do Python sobre um valor JSON (agentes.py:77 e :270: o que o modelo manda em {@code id} e {@code limite}).
 * Real trunca, {@code true} vale 1, texto aceita espaço em volta, sublinhado entre dígitos e dígito Unicode decimal. Falha
 * com {@link RuntimeException} cuja mensagem é a do Python.
 */
public final class PythonInt {

	/** {@code sys.int_info.default_max_str_digits}. */
	private static final int LIMITE_DE_DIGITOS = 4300;

	private PythonInt() {
	}

	public static BigInteger de(JsonNode valor) {
		if (valor == null || valor.isNull() || valor.isMissingNode()) {
			throw tipoInvalido("NoneType");
		}
		if (valor.isArray()) {
			throw tipoInvalido("list");
		}
		if (valor.isObject()) {
			throw tipoInvalido("dict");
		}
		if (valor.isBoolean()) {
			return valor.booleanValue() ? BigInteger.ONE : BigInteger.ZERO;
		}
		if (valor.isIntegralNumber()) {
			return valor.bigIntegerValue();
		}
		if (valor.isNumber()) {
			double real = valor.doubleValue();
			if (Double.isNaN(real)) {
				throw new IllegalArgumentException("cannot convert float NaN to integer");
			}
			if (Double.isInfinite(real)) {
				throw new ArithmeticException("cannot convert float infinity to integer");
			}
			return new BigDecimal(real).toBigInteger();
		}
		return doTexto(valor.asString());
	}

	private static RuntimeException tipoInvalido(String tipo) {
		return new IllegalArgumentException("int() argument must be a string, a bytes-like object or a real number, not '" + tipo + "'");
	}

	private static BigInteger doTexto(String original) {
		// _PyUnicode_TransformDecimalAndSpaceToASCII: espaço Unicode vira ' ' e dígito decimal vira ASCII
		var normalizado = new StringBuilder(original.length());
		original.codePoints().forEach(c -> {
			if (PythonTexto.espaco(c)) {
				normalizado.append(' ');
			}
			else if (c < 128) {
				normalizado.append((char) c);
			}
			else if (Character.getType(c) == Character.DECIMAL_DIGIT_NUMBER) {
				normalizado.append((char) ('0' + Character.digit(c, 10)));
			}
			else {
				normalizado.appendCodePoint(c);
			}
		});
		String texto = normalizado.toString();
		int inicio = 0;
		int fim = texto.length();
		while (inicio < fim && ehEspacoAscii(texto.charAt(inicio))) {
			inicio++;
		}
		while (fim > inicio && ehEspacoAscii(texto.charAt(fim - 1))) {
			fim--;
		}
		int i = inicio;
		boolean negativo = false;
		if (i < fim && (texto.charAt(i) == '+' || texto.charAt(i) == '-')) {
			negativo = texto.charAt(i) == '-';
			i++;
		}
		var digitos = new StringBuilder();
		boolean anteriorEraDigito = false;
		for (; i < fim; i++) {
			char c = texto.charAt(i);
			if (c >= '0' && c <= '9') {
				digitos.append(c);
				anteriorEraDigito = true;
			}
			else if (c == '_' && anteriorEraDigito && i + 1 < fim && texto.charAt(i + 1) >= '0' && texto.charAt(i + 1) <= '9') {
				anteriorEraDigito = false;
			}
			else {
				throw invalido(original);
			}
		}
		if (digitos.length() == 0) {
			throw invalido(original);
		}
		if (digitos.length() > LIMITE_DE_DIGITOS) {
			throw new IllegalArgumentException("Exceeds the limit (" + LIMITE_DE_DIGITOS + " digits) for integer string conversion: value has "
					+ digitos.length() + " digits; use sys.set_int_max_str_digits() to increase the limit");
		}
		BigInteger numero = new BigInteger(digitos.toString());
		return negativo ? numero.negate() : numero;
	}

	private static boolean ehEspacoAscii(char c) {
		return c == ' ' || (c >= 0x09 && c <= 0x0D);
	}

	private static RuntimeException invalido(String original) {
		return new IllegalArgumentException("invalid literal for int() with base 10: " + PythonTexto.repr(original));
	}
}
