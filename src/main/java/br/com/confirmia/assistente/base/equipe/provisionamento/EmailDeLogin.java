package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.util.Locale;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O e-mail como login (spec C, D3): em minúsculas e sem espaços nas pontas, no padrão de login do painel ({@code [a-z0-9._@-]{3,60}}), então {@code +}, acento
 * ou mais de 60 caracteres são recusados ("use outro e-mail"). A forma precisa ser {@code nome@dominio.tld}.
 */
public final class EmailDeLogin {

	private static final Pattern LOGIN = Pattern.compile("[a-z0-9._@-]{3,60}");
	private static final Pattern FORMA = Pattern.compile("[a-z0-9._-]+@[a-z0-9-]+([.][a-z0-9-]+)+");

	private EmailDeLogin() {
	}

	/** O e-mail normalizado, ou {@code null} se não serve de login. */
	public static @Nullable String normalizar(String texto) {
		String limpo = PythonTexto.strip(texto);
		for (int i = 0; i < limpo.length(); i++) {
			if (limpo.charAt(i) >= 0x80) {
				return null;
			}
		}
		limpo = limpo.toLowerCase(Locale.ROOT);
		return LOGIN.matcher(limpo).matches() && FORMA.matcher(limpo).matches() ? limpo : null;
	}
}
