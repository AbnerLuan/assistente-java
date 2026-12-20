package br.com.confirmia.assistente.canal.meta;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * A cifra do token da Meta por número (spec META, D10): o mesmo formato da {@code CifraDoGateway}, AES-256-GCM, IV novo de 12 bytes a cada cifra,
 * payload = Base64 de IV ‖ cifrado ‖ tag, sem AAD; o claro é o próprio token em UTF-8. Nenhuma mensagem de erro leva o token, o payload nem a chave.
 */
public final class CifraDaMeta {

	static final int TAMANHO_IV = 12;
	static final int TAMANHO_TAG = 16;
	private static final SecureRandom ALEATORIO = new SecureRandom();

	public static class ErroCifra extends IllegalArgumentException {

		public ErroCifra(String mensagem) {
			super(mensagem);
		}
	}

	private CifraDaMeta() {
	}

	public static String cifrar(String token, byte[] chave) {
		byte[] iv = new byte[TAMANHO_IV];
		ALEATORIO.nextBytes(iv);
		try {
			var cifra = Cipher.getInstance("AES/GCM/NoPadding");
			cifra.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(chave, "AES"), new GCMParameterSpec(TAMANHO_TAG * 8, iv));
			byte[] cifrado = cifra.doFinal(token.getBytes(StandardCharsets.UTF_8));
			byte[] saida = new byte[iv.length + cifrado.length];
			System.arraycopy(iv, 0, saida, 0, iv.length);
			System.arraycopy(cifrado, 0, saida, iv.length, cifrado.length);
			return Base64.getEncoder().encodeToString(saida);
		}
		catch (GeneralSecurityException | IllegalArgumentException erro) {
			// a mensagem pode carregar o parâmetro: só o tipo
			throw new IllegalStateException("falha ao cifrar (" + erro.getClass().getSimpleName() + ")");
		}
	}

	public static String decifrar(String payload, byte[] chave) {
		if (payload == null) {
			throw new ErroCifra("o payload não é um texto");
		}
		byte[] bruto;
		try {
			bruto = Base64.getDecoder().decode(payload);
		}
		catch (IllegalArgumentException invalido) {
			throw new ErroCifra("o payload não é Base64 válido");
		}
		if (bruto.length < TAMANHO_IV + TAMANHO_TAG) {
			throw new ErroCifra("o payload tem menos de 28 bytes");
		}
		try {
			var cifra = Cipher.getInstance("AES/GCM/NoPadding");
			cifra.init(Cipher.DECRYPT_MODE, new SecretKeySpec(chave, "AES"), new GCMParameterSpec(TAMANHO_TAG * 8, Arrays.copyOfRange(bruto, 0, TAMANHO_IV)));
			return new String(cifra.doFinal(bruto, TAMANHO_IV, bruto.length - TAMANHO_IV), StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException tagInvalida) {
			throw new ErroCifra("o payload não decifra com a chave (tag inválida)");
		}
	}

	/** Os 4 últimos caracteres, a única parte do token que a API devolve ({@code token_configurado} + sufixo). */
	public static String ultimos4(String token) {
		return token.length() <= 4 ? "" : token.substring(token.length() - 4);
	}
}
