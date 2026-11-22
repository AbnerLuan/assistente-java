package br.com.confirmia.assistente.nucleo;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * O {@code round()} do CPython (D6 da spec 15): com casas, arredonda o valor binário exato (meio-par só quando o binário é
 * exatamente o meio: {@code round(0.25, 1) = 0.2}, {@code round(0.35, 1) = 0.3}); sem casas, inteiro meio-par.
 */
public final class ArredondamentoDoPython {

	private ArredondamentoDoPython() {
	}

	/** {@code round(x, casas)} em float. */
	public static double round(double valor, int casas) {
		if (!Double.isFinite(valor)) {
			return valor;
		}
		double r = new BigDecimal(valor).setScale(casas, RoundingMode.HALF_EVEN).doubleValue();
		return r == 0.0 && (valor < 0 || Double.doubleToRawLongBits(valor) < 0) ? -0.0 : r;
	}

	/** {@code round(x)} sem casas: o inteiro mais próximo, meio-par ({@code 2500.5} dá {@code 2500}). */
	public static long inteiro(double valor) {
		return (long) Math.rint(valor);
	}
}
