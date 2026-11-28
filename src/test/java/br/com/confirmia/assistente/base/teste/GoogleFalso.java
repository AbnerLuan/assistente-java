package br.com.confirmia.assistente.base.teste;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Um servidor OIDC falso no loopback (spec C, C4): o endpoint de token e a JWKS, com chave RSA gerada na hora e {@code id_token} assinado de verdade. Nada de rede real: a porta é
 * efêmera de 127.0.0.1. O endpoint de token confere o {@code client_id}, o {@code client_secret}, o {@code redirect_uri} e o PKCE (S256 do {@code code_verifier} contra o desafio que a
 * autorização registrou) e guarda cada pedido para o teste olhar. Tudo sintético.
 */
public final class GoogleFalso implements AutoCloseable {

	public static final String CLIENT_ID = "cliente-sintetico-0001.apps.googleusercontent.test";
	public static final String CLIENT_SECRET = "segredo-sintetico-do-google-0001";
	public static final String EMISSOR = "https://accounts.google.com";
	public static final String KID = "chave-sintetica-a";

	/** Um código de autorização que o "Google" emitiu: o {@code id_token} que a troca devolve e o desafio PKCE do pedido. */
	private record Emitido(String idToken, String desafio) {
	}

	private final HttpServer servidor;
	private KeyPair par;
	private final Map<String, Emitido> codigos = new ConcurrentHashMap<>();
	private final Map<String, RSAKey> publicas = new LinkedHashMap<>();
	private final List<Map<String, String>> pedidosDeToken = new CopyOnWriteArrayList<>();
	private final AtomicInteger acessosAJwks = new AtomicInteger();
	private volatile boolean jwksFora;
	private volatile boolean tokenFora;
	private final AtomicInteger sequencia = new AtomicInteger();

	public GoogleFalso() {
		try {
			par = novaChave();
			publicas.put(KID, publica(KID, par));
			servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			servidor.createContext("/token", this::token);
			servidor.createContext("/jwks", this::jwks);
			servidor.start();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	public String urlBase() {
		return "http://127.0.0.1:" + servidor.getAddress().getPort();
	}

	@Override
	public void close() {
		servidor.stop(0);
	}

	/** Volta ao estado de início: só a chave de sempre na JWKS, no ar, sem pedidos nem códigos. */
	public synchronized void reiniciar() {
		jwksFora = false;
		tokenFora = false;
		codigos.clear();
		pedidosDeToken.clear();
		acessosAJwks.set(0);
		publicas.keySet().removeIf(k -> !KID.equals(k));
	}

	public List<Map<String, String>> pedidosDeToken() {
		return pedidosDeToken;
	}

	public int acessosAJwks() {
		return acessosAJwks.get();
	}

	public void jwksFora(boolean fora) {
		jwksFora = fora;
	}

	public void tokenFora(boolean fora) {
		tokenFora = fora;
	}

	/** Uma chave nova entra na JWKS (a rotação do Google); devolve o par para assinar. */
	public synchronized KeyPair rotacionar(String kid) {
		KeyPair novo = novaChave();
		publicas.put(kid, publica(kid, novo));
		return novo;
	}

	/** Um par RSA que NÃO está na JWKS (outra chave, a de quem forja). */
	public static KeyPair novaChave() {
		try {
			var gerador = KeyPairGenerator.getInstance("RSA");
			gerador.initialize(2048);
			return gerador.generateKeyPair();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static RSAKey publica(String kid, KeyPair par) {
		return new RSAKey.Builder((RSAPublicKey) par.getPublic()).keyID(kid).build();
	}

	// --- id_token ---

	/** Os claims de um {@code id_token} válido agora ({@code agora} é o relógio da aplicação nos testes). */
	public static Map<String, Object> claims(String sub, String email, String nonce, Instant agora) {
		var c = new LinkedHashMap<String, Object>();
		c.put("iss", EMISSOR);
		c.put("aud", CLIENT_ID);
		c.put("azp", CLIENT_ID);
		c.put("sub", sub);
		c.put("email", email);
		c.put("email_verified", true);
		c.put("name", "Dra. Ana Google");
		// Workspace de domínio próprio traz hd igual ao domínio do e-mail; Gmail não traz
		String dominio = email.substring(email.indexOf('@') + 1);
		if (!dominio.equals("gmail.com") && !dominio.equals("googlemail.com")) {
			c.put("hd", dominio);
		}
		c.put("nonce", nonce);
		c.put("iat", Date.from(agora));
		c.put("exp", Date.from(agora.plusSeconds(3600)));
		return c;
	}

	private static JWTClaimsSet conjunto(Map<String, Object> claims) {
		var b = new JWTClaimsSet.Builder();
		claims.forEach((k, v) -> {
			if (v != null) {
				b.claim(k, v);
			}
		});
		return b.build();
	}

	/** Assinado com a chave que está na JWKS ({@code kid} de sempre). */
	public String assinar(Map<String, Object> claims) {
		return assinar(claims, par, KID);
	}

	public static String assinar(Map<String, Object> claims, KeyPair com, String kid) {
		try {
			var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(kid).build(), conjunto(claims));
			jwt.sign(new RSASSASigner((RSAPrivateKey) com.getPrivate()));
			return jwt.serialize();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** {@code alg: none}: sem assinatura nenhuma. */
	public static String semAssinatura(Map<String, Object> claims) {
		return new PlainJWT(conjunto(claims)).serialize();
	}

	/** O ataque de confusão de algoritmo: HS256 com os bytes da chave pública como segredo, com o {@code kid} da JWKS. */
	public String comHs256(Map<String, Object> claims) {
		try {
			var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(KID).build(), conjunto(claims));
			jwt.sign(new MACSigner(par.getPublic().getEncoded()));
			return jwt.serialize();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	// --- códigos de autorização ---

	/** O Google autorizou: devolve o {@code code} que o retorno recebe; a troca devolve este {@code id_token} (e só se o verificador PKCE bater com o desafio). */
	public String autorizar(String desafio, String idToken) {
		String codigo = "codigo-sintetico-" + sequencia.incrementAndGet();
		codigos.put(codigo, new Emitido(idToken, desafio));
		return codigo;
	}

	/** Atalho: um {@code id_token} válido, com os claims alterados por {@code ajuste}. */
	public String autorizarCom(String desafio, String sub, String email, String nonce, Instant agora, Consumer<Map<String, Object>> ajuste) {
		var c = claims(sub, email, nonce, agora);
		ajuste.accept(c);
		return autorizar(desafio, assinar(c));
	}

	// --- os endpoints ---

	private void token(HttpExchange troca) throws IOException {
		var corpo = new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		var campos = new LinkedHashMap<String, String>();
		for (String par : corpo.split("&")) {
			int igual = par.indexOf('=');
			if (igual > 0) {
				campos.put(URLDecoder.decode(par.substring(0, igual), StandardCharsets.UTF_8),
						URLDecoder.decode(par.substring(igual + 1), StandardCharsets.UTF_8));
			}
		}
		pedidosDeToken.add(campos);
		if (tokenFora || !"POST".equals(troca.getRequestMethod())) {
			responder(troca, 500, "{\"error\":\"server_error\"}");
			return;
		}
		Emitido emitido = codigos.remove(campos.getOrDefault("code", ""));
		boolean confere = emitido != null && "authorization_code".equals(campos.get("grant_type")) && CLIENT_ID.equals(campos.get("client_id"))
				&& CLIENT_SECRET.equals(campos.get("client_secret")) && campos.get("redirect_uri") != null
				&& campos.get("redirect_uri").endsWith("/api/conta/google/retorno")
				&& campos.get("code_verifier") != null && emitido.desafio().equals(s256(campos.get("code_verifier")));
		if (!confere) {
			responder(troca, 400, "{\"error\":\"invalid_grant\"}");
			return;
		}
		responder(troca, 200,
				"{\"access_token\":\"acesso-sintetico\",\"token_type\":\"Bearer\",\"expires_in\":3599,\"id_token\":\"" + emitido.idToken() + "\"}");
	}

	private void jwks(HttpExchange troca) throws IOException {
		acessosAJwks.incrementAndGet();
		if (jwksFora) {
			responder(troca, 500, "{}");
			return;
		}
		JWKSet conjunto;
		synchronized (this) {
			conjunto = new JWKSet(List.copyOf(publicas.values()));
		}
		responder(troca, 200, conjunto.toString(true));
	}

	private static void responder(HttpExchange troca, int status, String corpo) throws IOException {
		byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
		troca.getResponseHeaders().add("Content-Type", "application/json");
		troca.sendResponseHeaders(status, bytes.length);
		try (var saida = troca.getResponseBody()) {
			saida.write(bytes);
		}
	}

	/** {@code BASE64URL(SHA-256(verificador))}: o desafio PKCE S256. */
	public static String s256(String verificador) {
		try {
			return Base64.getUrlEncoder().withoutPadding()
					.encodeToString(MessageDigest.getInstance("SHA-256").digest(verificador.getBytes(StandardCharsets.US_ASCII)));
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}
}
