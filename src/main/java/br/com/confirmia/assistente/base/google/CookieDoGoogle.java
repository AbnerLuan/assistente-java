package br.com.confirmia.assistente.base.google;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Segredos;

/**
 * O cookie que prende o fluxo do Google ao navegador que o começou (spec C, C4, D7): {@code __Host-dr_oauth}, HttpOnly, Secure, SameSite=Lax, Path=/ (o prefixo {@code __Host-}
 * exige tudo isso e proíbe Domain), 10 minutos. Leva {@code state}, {@code nonce} e o verificador do PKCE, assinados com HMAC-SHA256 (a chave é derivada do {@code JWT_SECRET} para esta
 * finalidade: quem não tem o segredo não forja um cookie, e um cookie de outro navegador não casa com o {@code state} da URL). O uso único do {@code state} é do banco; o cookie é apagado
 * no retorno.
 */
@Component
public class CookieDoGoogle {

	public static final String NOME = "__Host-dr_oauth";
	public static final Duration VIDA = Duration.ofMinutes(10);
	private static final SecureRandom ALEATORIO = new SecureRandom();

	/** O que o cookie guarda; {@code expiraEm} em segundos desde a época. */
	public record Fluxo(String state, String nonce, String verificador, long expiraEm) {

		@Override
		public String toString() {
			return "Fluxo[]";
		}

		/** O desafio PKCE (método S256): {@code BASE64URL(SHA-256(verificador))}. */
		public String desafio() {
			try {
				return Base64.getUrlEncoder().withoutPadding()
						.encodeToString(MessageDigest.getInstance("SHA-256").digest(verificador.getBytes(StandardCharsets.US_ASCII)));
			}
			catch (GeneralSecurityException erro) {
				throw new IllegalStateException(erro);
			}
		}
	}

	private final byte[] chave;
	private final Clock relogio;

	CookieDoGoogle(Segredos segredos, Clock relogio) {
		this.chave = hmac(segredos.jwtSecret().getBytes(StandardCharsets.UTF_8), "assistente.conta.google.cookie.v1");
		this.relogio = relogio;
	}

	/** Um fluxo novo: {@code state} e {@code nonce} de 32 bytes e o verificador PKCE de 32 bytes (43 caracteres, o mínimo da RFC 7636), todos aleatórios. */
	public Fluxo novo() {
		return new Fluxo(aleatorio(), aleatorio(), aleatorio(), relogio.instant().plus(VIDA).getEpochSecond());
	}

	/** O valor do cookie: {@code base64url(state.nonce.verificador.expira)} e a assinatura. */
	public String valor(Fluxo fluxo) {
		String corpo = Base64.getUrlEncoder().withoutPadding().encodeToString(
				(fluxo.state() + "." + fluxo.nonce() + "." + fluxo.verificador() + "." + fluxo.expiraEm()).getBytes(StandardCharsets.US_ASCII));
		return corpo + "." + assinar(corpo);
	}

	/** O cabeçalho {@code Set-Cookie} que grava o fluxo. */
	public String cabecalho(Fluxo fluxo) {
		return NOME + "=" + valor(fluxo) + "; Max-Age=" + VIDA.toSeconds() + "; Path=/; Secure; HttpOnly; SameSite=Lax";
	}

	/** O cookie que prende o código de troca ao navegador do retorno (login CSRF): {@code __Host-dr_troca}, SameSite=Lax (a troca é um POST same-origin; Strict pode não ir logo depois de uma navegação vinda do Google), 60 s (10 min para o usuário novo ler os termos). */
	public static final String NOME_DA_TROCA = "__Host-dr_troca";

	public static String cabecalhoDaTroca(String valor, long segundos) {
		return NOME_DA_TROCA + "=" + valor + "; Max-Age=" + segundos + "; Path=/; Secure; HttpOnly; SameSite=Lax";
	}

	public static String apagarTroca() {
		return NOME_DA_TROCA + "=; Max-Age=0; Path=/; Secure; HttpOnly; SameSite=Lax";
	}

	/** O cabeçalho {@code Set-Cookie} que apaga o cookie (o retorno sempre o apaga: uso único no navegador). */
	public static String apagar() {
		return NOME + "=; Max-Age=0; Path=/; Secure; HttpOnly; SameSite=Lax";
	}

	/** O fluxo do cookie, ou vazio se não existe, a assinatura não confere, está fora da forma ou venceu. */
	public Optional<Fluxo> ler(@Nullable String valor) {
		if (valor == null || valor.length() > 400) {
			return Optional.empty();
		}
		int ponto = valor.indexOf('.');
		if (ponto <= 0 || ponto != valor.lastIndexOf('.')) {
			return Optional.empty();
		}
		String corpo = valor.substring(0, ponto);
		String assinatura = valor.substring(ponto + 1);
		if (!MessageDigest.isEqual(assinar(corpo).getBytes(StandardCharsets.US_ASCII), assinatura.getBytes(StandardCharsets.US_ASCII))) {
			return Optional.empty();
		}
		try {
			String[] partes = new String(Base64.getUrlDecoder().decode(corpo), StandardCharsets.US_ASCII).split("[.]", -1);
			if (partes.length != 4 || partes[0].isEmpty() || partes[1].isEmpty() || partes[2].isEmpty()) {
				return Optional.empty();
			}
			long expiraEm = Long.parseLong(partes[3]);
			if (expiraEm <= relogio.instant().getEpochSecond()) {
				return Optional.empty();
			}
			return Optional.of(new Fluxo(partes[0], partes[1], partes[2], expiraEm));
		}
		catch (IllegalArgumentException forma) {
			return Optional.empty();
		}
	}

	private String assinar(String corpo) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(chave, corpo));
	}

	private static String aleatorio() {
		byte[] bytes = new byte[32];
		ALEATORIO.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static byte[] hmac(byte[] chave, String texto) {
		try {
			var mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(chave, "HmacSHA256"));
			return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
