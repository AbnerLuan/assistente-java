package br.com.confirmia.assistente.painel;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import br.com.confirmia.assistente.nucleo.PythonTexto;
import br.com.confirmia.assistente.nucleo.UrlDoPython;

/**
 * A conferência booleana do {@code validar_outro_painel}/{@code outro_painel_ligado} (rotas.py:416-490): as duas variáveis
 * presentes depois do strip, segredo com pelo menos 32 bytes em UTF-8, diferente do JWT_SECRET e URL válida. O passe fica
 * para a spec 09.
 */
public final class OutroPainel {

	private static final int MINIMO_DO_SEGREDO = 32;

	private OutroPainel() {
	}

	public static boolean ligado(String masterSecret, String outroUrl, String jwtSecret) {
		String segredo = masterSecret == null ? "" : PythonTexto.strip(masterSecret);
		String url = outroUrl == null ? "" : PythonTexto.strip(outroUrl);
		if (segredo.isEmpty() || url.isEmpty()) {
			return false;
		}
		if (segredo.getBytes(StandardCharsets.UTF_8).length < MINIMO_DO_SEGREDO) {
			return false;
		}
		if (jwtSecret != null && (segredo.equals(jwtSecret) || segredo.equals(PythonTexto.strip(jwtSecret)))) {
			return false;
		}
		return urlValida(url);
	}

	/** O {@code url_do_painel_valida}: sem espaço, não imprimível, # nem ?; sem usuário e senha; http(s) com host. */
	static boolean urlValida(String url) {
		for (int i = 0; i < url.length(); ) {
			int c = url.codePointAt(i);
			i += Character.charCount(c);
			if (PythonTexto.espacoOuNaoImprimivel(c) || c == '#' || c == '?') {
				return false;
			}
		}
		try {
			var partes = UrlDoPython.dividir(url);
			if (partes.host() == null || partes.comUsuario()) {
				return false;
			}
		}
		catch (IllegalArgumentException invalida) {
			return false;
		}
		String minusculo = url.toLowerCase(Locale.ROOT);
		return minusculo.startsWith("https://") || minusculo.startsWith("http://");
	}
}
