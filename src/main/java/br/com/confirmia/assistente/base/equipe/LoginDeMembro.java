package br.com.confirmia.assistente.base.equipe;

import java.util.Locale;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/** A regra do login de membro da equipe, uma só para a linha de comando ({@link EquipeCli}) e para a tela Pessoas (spec U5, U24): de 3 a 60 caracteres, minúsculo, sem acento. */
public final class LoginDeMembro {

	private static final Pattern VALIDO = Pattern.compile("[a-z0-9._@-]{3,60}");

	private LoginDeMembro() {
	}

	/** O login sem espaços nas pontas e em minúsculas, ou nulo se não serve. */
	public static @Nullable String normalizar(String texto) {
		String limpo = PythonTexto.strip(texto).toLowerCase(Locale.ROOT);
		return VALIDO.matcher(limpo).matches() ? limpo : null;
	}
}
