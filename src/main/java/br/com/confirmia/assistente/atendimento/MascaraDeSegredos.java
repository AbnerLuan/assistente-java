package br.com.confirmia.assistente.atendimento;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * A máscara de segredos da empresa (D12, endpoint._mascarar, endpoint.py:168-213): o segredo inteiro e, nos de 4 ou mais pontos de
 * código, todo trecho de 4 ou mais pontos de código que também seja trecho do segredo. Tudo conta PONTOS DE CÓDIGO (o
 * {@code len} do Python), não {@code char} UTF-16.
 */
public final class MascaraDeSegredos {

	/** Pedaço de segredo a partir deste tamanho também é mascarado; um segredo menor, só inteiro. */
	public static final int PEDACO_MINIMO = 4;
	public static final String MASCARA = "[credencial]";

	private MascaraDeSegredos() {
	}

	public static String mascarar(String texto, String segredo) {
		if (segredo.codePointCount(0, segredo.length()) < PEDACO_MINIMO) {
			return texto.replace(segredo, MASCARA);
		}
		int[] t = texto.codePoints().toArray();
		int[] s = segredo.codePoints().toArray();
		var saida = new StringBuilder(texto.length());
		int i = 0;
		while (i < t.length) {
			// O trecho mais longo do texto, a partir daqui, que também é trecho do segredo
			int tamanho = maiorTrecho(t, i, s);
			if (tamanho >= PEDACO_MINIMO) {
				saida.append(MASCARA);
				i += tamanho;
			}
			else {
				saida.appendCodePoint(t[i]);
				i++;
			}
		}
		return saida.toString();
	}

	/** O maior k tal que t[i..i+k) aparece em s (as posições de s onde o trecho ainda casa vão sendo filtradas). */
	private static int maiorTrecho(int[] t, int i, int[] s) {
		boolean[] vivas = new boolean[s.length];
		int quantas = 0;
		for (int j = 0; j < s.length; j++) {
			vivas[j] = s[j] == t[i];
			if (vivas[j]) {
				quantas++;
			}
		}
		if (quantas == 0) {
			return 0;
		}
		int tamanho = 1;
		while (i + tamanho < t.length) {
			int proximo = t[i + tamanho];
			int restantes = 0;
			// de trás para frente: a posição j só depende de vivas[j] (o trecho começava em j - tamanho + 1)
			for (int j = s.length - 1; j >= 0; j--) {
				// vivas[j] = o trecho de `tamanho` termina em j; segue vivo se s[j+1] == proximo
				boolean segue = vivas[j] && j + 1 < s.length && s[j + 1] == proximo;
				vivas[j] = false;
				if (segue) {
					vivas[j + 1] = true;
					restantes++;
				}
			}
			if (restantes == 0) {
				break;
			}
			tamanho++;
		}
		return tamanho;
	}

	/** Aplica os segredos na ordem dada (quem chama ordena do mais longo ao mais curto). */
	public static String semSegredo(String texto, Collection<String> segredos) {
		for (String segredo : segredos) {
			texto = mascarar(texto, segredo);
		}
		return texto;
	}

	/** Só o valor inteiro de cada segredo trocado pela máscara (o texto ao cliente não é picotado por um trecho comum). */
	public static String semSegredoInteiro(String texto, Collection<String> segredos) {
		for (String segredo : segredos) {
			texto = texto.replace(segredo, MASCARA);
		}
		return texto;
	}

	/** Do mais longo (em pontos de código) ao mais curto, sem vazios nem repetidos. */
	public static List<String> ordenar(Collection<String> segredos) {
		var unicos = new LinkedHashSet<String>();
		for (String s : segredos) {
			if (s != null && !s.isEmpty()) {
				unicos.add(s);
			}
		}
		var lista = new ArrayList<>(unicos);
		lista.sort(Comparator.comparingInt((String s) -> s.codePointCount(0, s.length())).reversed());
		return lista;
	}

	/**
	 * O AUTH_VALOR e a credencial embutida na URL: literal, decodificada e no {@code Authorization: Basic} que o httpx monta a partir
	 * dela (um endpoint pode ecoar o cabeçalho).
	 */
	public static List<String> segredosDoEndpoint(String urlBase, String authValor) {
		var segredos = new ArrayList<String>();
		segredos.add(authValor == null ? "" : authValor);
		if (urlBase != null && !urlBase.isEmpty()) {
			try {
				String netloc = LeituraDaConfigDaEmpresa.partir(urlBase).netloc();
				if (netloc.indexOf('@') >= 0) {
					String literal = netloc.substring(0, netloc.lastIndexOf('@'));
					int dp = literal.indexOf(':');
					String usuarioCru = dp >= 0 ? literal.substring(0, dp) : literal;
					String senhaCrua = dp >= 0 ? literal.substring(dp + 1) : "";
					String usuario = desfazerPercentual(usuarioCru);
					String senha = desfazerPercentual(senhaCrua);
					segredos.add(literal);
					segredos.add(usuarioCru);
					if (dp >= 0) {
						segredos.add(senhaCrua);
					}
					segredos.add(usuario + ":" + senha);
					segredos.add(usuario);
					segredos.add(senha);
					if (!usuario.isEmpty() || !senha.isEmpty()) {
						segredos.add(Base64.getEncoder().encodeToString((usuario + ":" + senha).getBytes(StandardCharsets.UTF_8)));
					}
				}
			}
			catch (IllegalArgumentException semPartes) {
				// o urlsplit não entende a URL: sem a credencial embutida (host() e _segredos() nunca levantam)
			}
		}
		return ordenar(segredos);
	}

	/** O {@code urllib.parse.unquote}: %XX em UTF-8, com U+FFFD onde os bytes não formam texto; % solto fica. */
	static String desfazerPercentual(String texto) {
		if (texto.indexOf('%') < 0) {
			return texto;
		}
		var saida = new StringBuilder();
		var bytes = new java.io.ByteArrayOutputStream();
		int i = 0;
		while (i < texto.length()) {
			char c = texto.charAt(i);
			if (c == '%' && i + 2 < texto.length() && Character.digit(texto.charAt(i + 1), 16) >= 0
					&& Character.digit(texto.charAt(i + 2), 16) >= 0 && texto.charAt(i + 1) < 128 && texto.charAt(i + 2) < 128) {
				bytes.write(Character.digit(texto.charAt(i + 1), 16) * 16 + Character.digit(texto.charAt(i + 2), 16));
				i += 3;
				continue;
			}
			if (bytes.size() > 0) {
				saida.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
				bytes.reset();
			}
			saida.append(c);
			i++;
		}
		if (bytes.size() > 0) {
			saida.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
		}
		return saida.toString();
	}
}
