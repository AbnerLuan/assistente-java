package br.com.confirmia.assistente.painel;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import br.com.confirmia.assistente.nucleo.PythonTexto;
import br.com.confirmia.assistente.nucleo.UrlDoPython;

/**
 * A conferência booleana do {@code validar_outro_painel}/{@code outro_painel_ligado} (rotas.py:416-490): as duas variáveis
 * presentes depois do strip, segredo com pelo menos 32 bytes em UTF-8, diferente do JWT_SECRET e URL válida.
 * {@link #validar} é a versão da subida, com as mensagens do Python (spec 09, D10).
 */
public final class OutroPainel {

	private static final int MINIMO_DO_SEGREDO = 32;

	private OutroPainel() {
	}

	public static boolean ligado(String masterSecret, String outroUrl, String jwtSecret) {
		try {
			validar(masterSecret, outroUrl, jwtSecret);
		}
		catch (ErroConfiguracaoPainel invalida) {
			return false;
		}
		return !(masterSecret == null || PythonTexto.strip(masterSecret).isEmpty());
	}

	/**
	 * O {@code validar_outro_painel} (rotas.py:441-463): as duas vazias é recurso desligado; qualquer outra combinação
	 * inválida lança, com a mensagem do Python. A mensagem cita a variável e nunca o valor.
	 */
	public static void validar(String masterSecret, String outroUrl, String jwtSecret) {
		String segredo = masterSecret == null ? "" : PythonTexto.strip(masterSecret);
		String url = outroUrl == null ? "" : PythonTexto.strip(outroUrl);
		if (segredo.isEmpty() && url.isEmpty()) {
			return;
		}
		if (segredo.isEmpty()) {
			throw new ErroConfiguracaoPainel("PAINEL_OUTRO_URL preenchida sem PAINEL_MASTER_SECRET: preencha as duas (o mesmo "
					+ "PAINEL_MASTER_SECRET nas duas instalações) ou deixe as duas vazias");
		}
		if (url.isEmpty()) {
			throw new ErroConfiguracaoPainel(
					"PAINEL_MASTER_SECRET preenchido sem PAINEL_OUTRO_URL: preencha as duas ou deixe as duas vazias");
		}
		if (segredo.getBytes(StandardCharsets.UTF_8).length < MINIMO_DO_SEGREDO) {
			throw new ErroConfiguracaoPainel(
					"PAINEL_MASTER_SECRET curto demais: precisa de pelo menos " + MINIMO_DO_SEGREDO + " bytes");
		}
		if (jwtSecret != null && (segredo.equals(jwtSecret) || segredo.equals(PythonTexto.strip(jwtSecret)))) {
			throw new ErroConfiguracaoPainel("PAINEL_MASTER_SECRET não pode ser igual ao JWT_SECRET: gere outro valor");
		}
		if (!urlValida(url)) {
			throw new ErroConfiguracaoPainel("PAINEL_OUTRO_URL inválida: precisa começar com https:// ou http:// e ter o "
					+ "endereço do outro painel, com porta numérica (se houver) e sem usuário, senha, ? ou #");
		}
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
