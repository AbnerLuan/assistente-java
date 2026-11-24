package br.com.confirmia.assistente.base.banco;

/**
 * Trechos de SQL que o SQLite e o PostgreSQL executam com o mesmo resultado e o mesmo tipo Java (F1b, D3).
 */
public final class SqlPortavel {

	private SqlPortavel() {
	}

	/**
	 * O {@code total(x)} do SQLite: soma real, {@code 0.0} quando não há linha nem valor não nulo. Com {@code sum} puro a soma de
	 * inteiros sairia inteira ({@code 12} em vez de {@code 12.0}).
	 */
	public static String somaReal(String expressao) {
		return "CAST(coalesce(sum(" + expressao + "), 0) AS DOUBLE PRECISION)";
	}
}
