package br.com.confirmia.assistente.base.banco;

import org.jspecify.annotations.Nullable;

/**
 * Coluna booleana lida de um mapa genérico ({@code listOfRows}, {@code SELECT *}): o SQLite devolve 0/1 e o PostgreSQL devolve
 * {@code boolean}. Onde há {@code ResultSet}, use {@code rs.getBoolean}.
 */
public final class BooleanoDoBanco {

	private BooleanoDoBanco() {
	}

	public static boolean de(@Nullable Object valor) {
		if (valor instanceof Boolean b) {
			return b;
		}
		return valor instanceof Number n && n.longValue() != 0;
	}
}
