package br.com.confirmia.assistente.nucleo;

/**
 * Só o que a rede segura lê do {@code urlsplit} do Python 3.13: esquema, {@code hostname} (minúsculo, sem colchetes nem
 * usuário e senha) e {@code port}. Onde o Python levanta ValueError (colchete sem par, IPv6 inválido entre colchetes, porta
 * que não é número ou fora de 0 a 65535) aqui é IllegalArgumentException.
 */
public final class UrlDoPython {

	public record Partes(String esquema, String host, int porta, boolean comUsuario) {
	}

	private UrlDoPython() {
	}

	private static final String SEMPRE_SEGURO = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-~";

	/**
	 * O {@code urllib.parse.quote(texto, safe=...)} do Python: UTF-8, {@code A-Za-z0-9_.-~} e os caracteres de {@code seguros}
	 * ficam, o resto vira {@code %XX} maiúsculo. Surrogate solto não codifica (UnicodeEncodeError).
	 */
	public static String quote(String texto, String seguros) {
		var saida = new StringBuilder();
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (Character.isSurrogate(c) && !(Character.isHighSurrogate(c) && i + 1 < texto.length()
					&& Character.isLowSurrogate(texto.charAt(i + 1)))) {
				throw new IllegalArgumentException("'utf-8' codec can't encode character: surrogates not allowed");
			}
			if (Character.isHighSurrogate(c)) {
				i++;
				for (byte b : texto.substring(i - 1, i + 1).getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
					saida.append('%').append(String.format("%02X", b & 0xFF));
				}
			}
			else if (c < 0x80 && (SEMPRE_SEGURO.indexOf(c) >= 0 || seguros.indexOf(c) >= 0)) {
				saida.append(c);
			}
			else {
				for (byte b : String.valueOf(c).getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
					saida.append('%').append(String.format("%02X", b & 0xFF));
				}
			}
		}
		return saida.toString();
	}

	/** O {@code quote_plus}: o espaço vira {@code +} e o resto como o {@link #quote}. */
	public static String quotePlus(String texto) {
		return quote(texto, " ").replace(' ', '+');
	}

	public static Partes dividir(String original) {
		// urlsplit: tira os C0 e o espaço do começo e remove tab, CR e LF de qualquer lugar
		int inicio = 0;
		while (inicio < original.length() && original.charAt(inicio) <= 0x20) {
			inicio++;
		}
		String url = original.substring(inicio).replace("\t", "").replace("\r", "").replace("\n", "");
		String esquema = "";
		int doisPontos = url.indexOf(':');
		if (doisPontos > 0 && ehLetraAscii(url.charAt(0)) && url.substring(0, doisPontos).chars().allMatch(UrlDoPython::doEsquema)) {
			esquema = url.substring(0, doisPontos).toLowerCase(java.util.Locale.ROOT);
			url = url.substring(doisPontos + 1);
		}
		String netloc = "";
		if (url.startsWith("//")) {
			int fim = url.length();
			for (char delimitador : new char[] { '/', '?', '#' }) {
				int pos = url.indexOf(delimitador, 2);
				if (pos >= 0 && pos < fim) {
					fim = pos;
				}
			}
			netloc = url.substring(2, fim);
			boolean abre = netloc.indexOf('[') >= 0;
			boolean fecha = netloc.indexOf(']') >= 0;
			if (abre != fecha) {
				throw new IllegalArgumentException("Invalid IPv6 URL");
			}
			if (abre) {
				String entreColchetes = netloc.substring(netloc.indexOf('[') + 1);
				entreColchetes = entreColchetes.substring(0, Math.max(entreColchetes.indexOf(']'), 0));
				conferirEntreColchetes(entreColchetes);
			}
		}
		boolean comUsuario = netloc.indexOf('@') >= 0;
		String infoDoHost = netloc.substring(netloc.lastIndexOf('@') + 1);
		String host;
		String porta;
		int abre = infoDoHost.indexOf('[');
		if (abre >= 0) {
			String resto = infoDoHost.substring(abre + 1);
			int fecha = resto.indexOf(']');
			host = fecha >= 0 ? resto.substring(0, fecha) : resto;
			String aposHost = fecha >= 0 ? resto.substring(fecha + 1) : "";
			int dp = aposHost.indexOf(':');
			porta = dp >= 0 ? aposHost.substring(dp + 1) : "";
		}
		else {
			int dp = infoDoHost.indexOf(':');
			host = dp >= 0 ? infoDoHost.substring(0, dp) : infoDoHost;
			porta = dp >= 0 ? infoDoHost.substring(dp + 1) : "";
		}
		int numero = 0;
		if (!porta.isEmpty()) {
			if (!porta.chars().allMatch(c -> c >= '0' && c <= '9') || porta.length() > 9) {
				throw new IllegalArgumentException("Port could not be cast to integer value");
			}
			numero = Integer.parseInt(porta);
			if (numero > 65535) {
				throw new IllegalArgumentException("Port out of range 0-65535");
			}
		}
		if (host.isEmpty()) {
			return new Partes(esquema, null, numero, comUsuario);
		}
		int escopo = host.indexOf('%');
		String minusculo = escopo < 0 ? host.toLowerCase(java.util.Locale.ROOT)
				: host.substring(0, escopo).toLowerCase(java.util.Locale.ROOT) + host.substring(escopo);
		return new Partes(esquema, minusculo, numero, comUsuario);
	}

	/** O {@code _check_bracketed_host}: entre colchetes só vale IPv6 (ou o formato futuro "v...") */
	private static void conferirEntreColchetes(String host) {
		if (host.startsWith("v")) {
			if (!host.matches("v[0-9a-fA-F]+[.].+")) {
				throw new IllegalArgumentException("IPvFuture address is invalid");
			}
			return;
		}
		byte[] bytes = host.indexOf(':') < 0 ? null : RedeSegura.bytesDoIp(host);
		if (bytes == null) {
			throw new IllegalArgumentException("Invalid IPv6 URL");
		}
	}

	private static boolean ehLetraAscii(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
	}

	private static boolean doEsquema(int c) {
		return ehLetraAscii((char) c) || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.';
	}
}
