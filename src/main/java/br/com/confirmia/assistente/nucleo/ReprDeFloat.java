package br.com.confirmia.assistente.nucleo;

import java.math.BigDecimal;

/**
 * O {@code repr} de {@code float} do Python (garantia 1): os dígitos mais curtos que voltam ao mesmo valor, notação
 * científica com {@code decpt <= -4} ou {@code decpt > 16} e expoente com sinal e pelo menos dois dígitos
 * ({@code 1e-05}, {@code 1e+16}). O Jackson escreveria {@code 5.0E-4}.
 */
public final class ReprDeFloat {

	private ReprDeFloat() {
	}

	/**
	 * O Double.toString mostra no mínimo 2 dígitos ("4.9E-324"), e nos subnormais um só já volta ao valor ("5e-324"): tenta
	 * os dois arredondamentos de 1 dígito e fica com o que volta ao mesmo valor, o mais perto do valor exato.
	 */
	private static BigDecimal comUmDigito(double absoluto, BigDecimal dois) {
		BigDecimal exato = new BigDecimal(absoluto);
		BigDecimal melhor = dois;
		BigDecimal distancia = null;
		for (var modo : new java.math.RoundingMode[] { java.math.RoundingMode.DOWN, java.math.RoundingMode.UP }) {
			BigDecimal candidato = dois.round(new java.math.MathContext(1, modo));
			if (candidato.doubleValue() == absoluto) {
				BigDecimal d = candidato.subtract(exato).abs();
				if (distancia == null || d.compareTo(distancia) < 0) {
					melhor = candidato;
					distancia = d;
				}
			}
		}
		return melhor.stripTrailingZeros();
	}

	/** Só valores finitos: NaN e infinito não saem em resposta nenhuma. */
	public static String repr(double valor) {
		boolean negativo = Double.doubleToRawLongBits(valor) < 0;
		String sinal = negativo ? "-" : "";
		if (valor == 0.0) {
			return sinal + "0.0";
		}
		// Double.toString (JDK 19+) já dá os dígitos mais curtos; aqui só se reescreve no formato do Python
		double absoluto = Math.abs(valor);
		BigDecimal decimal = new BigDecimal(Double.toString(absoluto)).stripTrailingZeros();
		if (decimal.precision() == 2) {
			decimal = comUmDigito(absoluto, decimal);
		}
		String digitos = decimal.unscaledValue().toString();
		int decpt = digitos.length() - decimal.scale();
		if (decpt > -4 && decpt <= 16) {
			if (decpt <= 0) {
				return sinal + "0." + "0".repeat(-decpt) + digitos;
			}
			if (decpt >= digitos.length()) {
				return sinal + digitos + "0".repeat(decpt - digitos.length()) + ".0";
			}
			return sinal + digitos.substring(0, decpt) + "." + digitos.substring(decpt);
		}
		int expoente = decpt - 1;
		String mantissa = digitos.length() == 1 ? digitos : digitos.charAt(0) + "." + digitos.substring(1);
		return sinal + mantissa + "e" + (expoente < 0 ? "-" : "+") + String.format("%02d", Math.abs(expoente));
	}
}
