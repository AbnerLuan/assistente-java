package br.com.confirmia.assistente.base.google;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import org.apache.hc.client5.http.classic.methods.ClassicHttpRequests;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import br.com.confirmia.assistente.base.http.ClienteHttp;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A conversa com o Google (spec C, C4, D7): troca o {@code code} no endpoint de token ({@code client_secret} + o verificador do PKCE, em formulário) e confere o {@code id_token}:
 * <ul>
 * <li>só {@code RS256} (um {@code alg: none} ou {@code HS256} nem chega à conferência), a assinatura pela chave do {@code kid} na JWKS ({@link ChavesDoGoogle});
 * <li>{@code iss} entre os emissores aceitos, {@code aud} com o nosso client id (e, se houver mais de uma audiência, {@code azp} igual a ele);
 * <li>{@code exp} no futuro e {@code iat} presente, nem do futuro nem de mais de 10 minutos atrás (com 60 s de folga de relógio para os dois lados);
 * <li>{@code nonce} igual ao do cookie, em tempo constante;
 * <li>{@code sub} e {@code email} presentes e {@code email_verified} verdadeiro.
 * </ul>
 * Qualquer falha é {@link FalhaNoGoogle}, sem token, código, segredo nem corpo na mensagem.
 */
@Component
public class ClienteDoGoogle {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Duration FOLGA = Duration.ofSeconds(60);
	private static final Duration IDADE_MAXIMA = Duration.ofMinutes(10);
	private static final int LIMITE_DA_RESPOSTA = 100_000;

	private final ConfigDoGoogle config;
	private final ChavesDoGoogle chaves;
	private final Clock relogio;
	private final URI tokenUrl;
	private final CloseableHttpClient http;

	ClienteDoGoogle(ConfigDoGoogle config, ChavesDoGoogle chaves, Clock relogio) {
		this.config = config;
		this.chaves = chaves;
		this.relogio = relogio;
		this.tokenUrl = URI.create(config.tokenUrl());
		this.http = ClienteHttp.criar(config.prazo());
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	/** Troca o código e devolve quem o Google disse que é; {@link FalhaNoGoogle} em qualquer falha. */
	public IdentidadeDoGoogle identificar(String codigo, CookieDoGoogle.Fluxo fluxo) {
		return conferir(trocar(codigo, fluxo.verificador()), fluxo.nonce());
	}

	private String trocar(String codigo, String verificador) {
		var corpo = new StringBuilder();
		campo(corpo, "grant_type", "authorization_code");
		campo(corpo, "code", codigo);
		campo(corpo, "client_id", config.clientId());
		campo(corpo, "client_secret", config.clientSecret());
		campo(corpo, "redirect_uri", config.retorno());
		campo(corpo, "code_verifier", verificador);
		var pedido = ClassicHttpRequests.create("POST", tokenUrl);
		pedido.addHeader("Accept", "application/json");
		pedido.setEntity(new StringEntity(corpo.toString(), ContentType.APPLICATION_FORM_URLENCODED));
		Object[] lida;
		try {
			lida = http.execute(pedido,
					r -> new Object[]{r.getCode(), r.getEntity() == null ? "" : EntityUtils.toString(r.getEntity(), StandardCharsets.UTF_8)});
		}
		catch (IOException | RuntimeException erro) {
			// A mensagem da exceção pode trazer a URL: só o tipo vai adiante
			throw new FalhaNoGoogle("o endpoint de token do Google não respondeu (" + erro.getClass().getSimpleName() + ")");
		}
		int status = (Integer) lida[0];
		String resposta = (String) lida[1];
		if (status != 200 || resposta.length() > LIMITE_DA_RESPOSTA) {
			throw new FalhaNoGoogle("o endpoint de token do Google recusou a troca (" + status + ")");
		}
		try {
			JsonNode no = JSON.readTree(resposta).get("id_token");
			if (no == null || !no.isString() || no.asString().isBlank()) {
				throw new FalhaNoGoogle("a resposta do Google veio sem id_token");
			}
			return no.asString();
		}
		catch (RuntimeException naoEJson) {
			if (naoEJson instanceof FalhaNoGoogle falha) {
				throw falha;
			}
			throw new FalhaNoGoogle("a resposta do Google não é um JSON");
		}
	}

	/** A conferência do {@code id_token} (ver a descrição da classe); separada para ser testada sem o endpoint de token. */
	IdentidadeDoGoogle conferir(String idToken, String nonceEsperado) {
		try {
			SignedJWT jwt = SignedJWT.parse(idToken);
			String kid = jwt.getHeader().getKeyID();
			if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm()) || kid == null || kid.isEmpty()) {
				throw new FalhaNoGoogle("o id_token não é RS256 com kid");
			}
			if (!jwt.verify(new RSASSAVerifier(chaves.chave(kid)))) {
				throw new FalhaNoGoogle("a assinatura do id_token não confere");
			}
			JWTClaimsSet claims = jwt.getJWTClaimsSet();
			return claims(claims, nonceEsperado);
		}
		catch (ParseException | JOSEException | RuntimeException erro) {
			if (erro instanceof FalhaNoGoogle falha) {
				throw falha;
			}
			throw new FalhaNoGoogle("o id_token não pôde ser conferido (" + erro.getClass().getSimpleName() + ")");
		}
	}

	private IdentidadeDoGoogle claims(JWTClaimsSet claims, String nonceEsperado) throws ParseException {
		Instant agora = relogio.instant();
		String emissor = claims.getIssuer();
		if (emissor == null || !config.emissores().contains(emissor)) {
			throw new FalhaNoGoogle("iss do id_token não é o do Google");
		}
		List<String> audiencia = claims.getAudience();
		if (audiencia == null || !audiencia.contains(config.clientId())) {
			throw new FalhaNoGoogle("aud do id_token não é o nosso client id");
		}
		if (audiencia.size() > 1 && !config.clientId().equals(claims.getStringClaim("azp"))) {
			throw new FalhaNoGoogle("azp do id_token não é o nosso client id");
		}
		Date exp = claims.getExpirationTime();
		if (exp == null || !exp.toInstant().isAfter(agora.minus(FOLGA))) {
			throw new FalhaNoGoogle("id_token vencido");
		}
		Date iat = claims.getIssueTime();
		if (iat == null || iat.toInstant().isAfter(agora.plus(FOLGA)) || iat.toInstant().isBefore(agora.minus(IDADE_MAXIMA).minus(FOLGA))) {
			throw new FalhaNoGoogle("iat do id_token fora da janela");
		}
		String nonce = claims.getStringClaim("nonce");
		if (nonce == null || !MessageDigest.isEqual(nonce.getBytes(StandardCharsets.UTF_8), nonceEsperado.getBytes(StandardCharsets.UTF_8))) {
			throw new FalhaNoGoogle("nonce do id_token não confere");
		}
		if (!verdadeiro(claims.getClaim("email_verified"))) {
			throw new FalhaNoGoogle("o Google não verificou o e-mail");
		}
		String sub = claims.getSubject();
		String email = claims.getStringClaim("email");
		if (sub == null || sub.isBlank() || sub.length() > 255 || email == null || email.isBlank() || email.length() > 320) {
			throw new FalhaNoGoogle("id_token sem sub ou e-mail");
		}
		String nome = claims.getStringClaim("name");
		String hd = claims.getStringClaim("hd");
		return new IdentidadeDoGoogle(sub, email, nome == null || nome.isBlank() ? email : nome.strip(), hd == null || hd.isBlank() ? null : hd.strip());
	}

	/** O Google manda booleano; aceita-se também o texto {@code "true"} (o que a documentação antiga mostrava), nunca outro valor. */
	private static boolean verdadeiro(@Nullable Object valor) {
		return Boolean.TRUE.equals(valor) || "true".equals(valor);
	}

	private static void campo(StringBuilder corpo, String nome, String valor) {
		if (!corpo.isEmpty()) {
			corpo.append('&');
		}
		corpo.append(nome).append('=').append(URLEncoder.encode(valor, StandardCharsets.UTF_8));
	}
}
