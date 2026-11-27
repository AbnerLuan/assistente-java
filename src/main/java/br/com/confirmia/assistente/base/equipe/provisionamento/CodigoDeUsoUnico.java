package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Os tokens dos links (spec C, C2, D5, D6, D16): 32 bytes aleatórios em base64 sem preenchimento; no banco só o SHA-256 (hex). Quem sabe o hash não reconstrói o token. O token
 * que não tem a forma exata (43 caracteres de {@code [A-Za-z0-9_-]}) nem chega ao banco: é um link vencido.
 */
final class CodigoDeUsoUnico {

	private static final SecureRandom ALEATORIO = new SecureRandom();
	private static final Pattern FORMA = Pattern.compile("[A-Za-z0-9_-]{43}");

	private CodigoDeUsoUnico() {
	}

	static String gerar() {
		byte[] bytes = new byte[32];
		ALEATORIO.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	static boolean formaValida(String token) {
		return FORMA.matcher(token).matches();
	}

	static String hash(String token) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
