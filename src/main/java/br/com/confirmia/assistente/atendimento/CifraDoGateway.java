package br.com.confirmia.assistente.atendimento;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import br.com.confirmia.assistente.nucleo.JsonDoPythonLido;

/**
 * A cifra do gateway (gateway.py:237-265, seção 3 do contrato): AES-256-GCM, IV novo de 12 bytes a cada cifra, payload = Base64 de
 * IV ‖ cifrado ‖ tag, sem AAD. A mensagem de {@link ErroCifra} nunca leva o payload nem a chave.
 */
public final class CifraDoGateway {

	static final int TAMANHO_IV = 12;
	static final int TAMANHO_TAG = 16;
	private static final SecureRandom ALEATORIO = new SecureRandom();
	/** O que o {@code b64decode(validate=True)} aceita: alfabeto padrão, com no máximo dois "=" no fim. */
	private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/]*={0,2}");

	public static class ErroCifra extends IllegalArgumentException {

		public ErroCifra(String mensagem) {
			super(mensagem);
		}
	}

	private CifraDoGateway() {
	}

	/** {@code json.dumps(dados, ensure_ascii=False, separators=(",", ":"))}. */
	public static String claro(Map<String, Object> dados) {
		return JsonDoPythonLido.dumpsCompacto(dados, false);
	}

	public static String cifrar(Map<String, Object> dados, byte[] chave) {
		byte[] iv = new byte[TAMANHO_IV];
		ALEATORIO.nextBytes(iv);
		return cifrar(dados, chave, iv);
	}

	/** Só para o vetor do contrato. */
	public static String cifrar(Map<String, Object> dados, byte[] chave, byte[] iv) {
		try {
			var cifra = Cipher.getInstance("AES/GCM/NoPadding");
			cifra.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(chave, "AES"), new GCMParameterSpec(TAMANHO_TAG * 8, iv));
			byte[] cifrado = cifra.doFinal(claro(dados).getBytes(StandardCharsets.UTF_8));
			byte[] saida = new byte[iv.length + cifrado.length];
			System.arraycopy(iv, 0, saida, 0, iv.length);
			System.arraycopy(cifrado, 0, saida, iv.length, cifrado.length);
			return Base64.getEncoder().encodeToString(saida);
		}
		catch (java.security.GeneralSecurityException erro) {
			// a mensagem pode carregar o parâmetro: só o tipo
			throw new IllegalStateException("falha ao cifrar (" + erro.getClass().getSimpleName() + ")");
		}
	}

	/** O {@code b64decode(texto.encode("ascii"), validate=True)}: null quando o Python levantaria. */
	static byte[] base64Estrito(String texto) {
		if (texto == null || !texto.chars().allMatch(c -> c < 128) || !BASE64.matcher(texto).matches() || texto.length() % 4 != 0) {
			return null;
		}
		try {
			return Base64.getDecoder().decode(texto);
		}
		catch (IllegalArgumentException invalido) {
			return null;
		}
	}

	public static Map<String, Object> decifrar(String payload, byte[] chave) {
		if (payload == null) {
			throw new ErroCifra("o payload não é um texto");
		}
		byte[] bruto = base64Estrito(payload);
		if (bruto == null) {
			throw new ErroCifra("o payload não é Base64 válido");
		}
		if (bruto.length < TAMANHO_IV + TAMANHO_TAG) {
			throw new ErroCifra("o payload tem menos de 28 bytes");
		}
		byte[] claro;
		try {
			var cifra = Cipher.getInstance("AES/GCM/NoPadding");
			cifra.init(Cipher.DECRYPT_MODE, new SecretKeySpec(chave, "AES"),
					new GCMParameterSpec(TAMANHO_TAG * 8, Arrays.copyOfRange(bruto, 0, TAMANHO_IV)));
			claro = cifra.doFinal(bruto, TAMANHO_IV, bruto.length - TAMANHO_IV);
		}
		catch (java.security.GeneralSecurityException | IllegalArgumentException tagInvalida) {
			throw new ErroCifra("o payload não decifra com a chave (tag inválida)");
		}
		String texto;
		try {
			texto = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(claro)).toString();
		}
		catch (CharacterCodingException naoUtf8) {
			throw new ErroCifra("o texto decifrado não é UTF-8");
		}
		Object dados;
		try {
			dados = JsonDoPythonLido.ler(texto);
		}
		catch (RuntimeException | StackOverflowError naoJson) {
			throw new ErroCifra("o texto decifrado não é JSON");
		}
		if (!(dados instanceof Map<?, ?>)) {
			throw new ErroCifra("o texto decifrado não é um objeto JSON");
		}
		@SuppressWarnings("unchecked")
		var mapa = (Map<String, Object>) normalizar(dados);
		return mapa;
	}

	/** O int do Python em Integer, Long ou (acima disso) BigInteger, como o resto do código lê números do JSON. */
	private static Object normalizar(Object valor) {
		if (valor instanceof java.math.BigInteger inteiro) {
			if (inteiro.bitLength() < 32) {
				return inteiro.intValue();
			}
			return inteiro.bitLength() < 64 ? (Object) inteiro.longValue() : inteiro;
		}
		if (valor instanceof Map<?, ?> mapa) {
			var copia = new java.util.LinkedHashMap<String, Object>();
			mapa.forEach((k, v) -> copia.put((String) k, normalizar(v)));
			return copia;
		}
		if (valor instanceof java.util.List<?> lista) {
			var copia = new java.util.ArrayList<Object>();
			lista.forEach(v -> copia.add(normalizar(v)));
			return copia;
		}
		return valor;
	}
}
