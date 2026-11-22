package br.com.confirmia.assistente.atendimento;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import tools.jackson.databind.json.JsonMapper;

/** A cifra do contrato v2 escrita à parte no teste (JCA direto), para a empresa falsa não depender da cifra de produção. */
public final class CifraDeTeste {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final SecureRandom ALEATORIO = new SecureRandom();

	private CifraDeTeste() {
	}

	public static String cifrar(Map<String, Object> dados, byte[] chave) {
		return cifrarTexto(escaparSurrogateSolto(JSON.writeValueAsString(dados)), chave);
	}

	/** Surrogate solto não sobrevive ao UTF-8: vai como barra-u-hex dentro do JSON (o json.loads do Python o lê de volta solto). */
	static String escaparSurrogateSolto(String json) {
		var saida = new StringBuilder();
		for (int i = 0; i < json.length(); i++) {
			char c = json.charAt(i);
			if (Character.isHighSurrogate(c) && i + 1 < json.length() && Character.isLowSurrogate(json.charAt(i + 1))) {
				saida.append(c).append(json.charAt(++i));
			}
			else if (Character.isSurrogate(c)) {
				saida.append(String.format("\\u%04x", (int) c));
			}
			else {
				saida.append(c);
			}
		}
		return saida.toString();
	}

	public static String cifrarTexto(String claro, byte[] chave) {
		try {
			byte[] iv = new byte[12];
			ALEATORIO.nextBytes(iv);
			var c = Cipher.getInstance("AES/GCM/NoPadding");
			c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(chave, "AES"), new GCMParameterSpec(128, iv));
			byte[] cifrado = c.doFinal(claro.getBytes(StandardCharsets.UTF_8));
			byte[] tudo = new byte[iv.length + cifrado.length];
			System.arraycopy(iv, 0, tudo, 0, iv.length);
			System.arraycopy(cifrado, 0, tudo, iv.length, cifrado.length);
			return Base64.getEncoder().encodeToString(tudo);
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	@SuppressWarnings("unchecked")
	public static Map<String, Object> decifrar(String payload, byte[] chave) {
		try {
			byte[] tudo = Base64.getDecoder().decode(payload);
			var c = Cipher.getInstance("AES/GCM/NoPadding");
			c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(chave, "AES"), new GCMParameterSpec(128, tudo, 0, 12));
			byte[] claro = c.doFinal(tudo, 12, tudo.length - 12);
			return JSON.readValue(new String(claro, StandardCharsets.UTF_8), Map.class);
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}
}
