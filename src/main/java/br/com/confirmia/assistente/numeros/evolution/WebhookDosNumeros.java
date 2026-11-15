package br.com.confirmia.assistente.numeros.evolution;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

/**
 * Token HMAC por instância e a sincronização do webhook da Evolution (numeros.py: validar_segredo, token,
 * sincronizar_webhook). O controller checa o perfil antes de chamar.
 */
@Component
public class WebhookDosNumeros {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	static final int MINIMO_BYTES = 32;
	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	static {
		SemRetentativa.garantir();
	}
	private static final List<String> EVENTOS = List.of("MESSAGES_UPSERT", "CONNECTION_UPDATE", "QRCODE_UPDATED");

	private final byte[] segredo;
	private final String evolutionUrl;
	private final String evolutionKey;
	private final String botUrl;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT)
		.followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper json = new ObjectMapper();

	WebhookDosNumeros(@Value("${assistente.webhook-secret:}") String segredo,
			@Value("${assistente.evolution-url:}") String evolutionUrl,
			@Value("${assistente.evolution-key:}") String evolutionKey,
			@Value("${assistente.bot-url-interna-url:}") String botUrl) {
		// Derruba a subida; o valor nunca entra na mensagem
		if (segredo == null || segredo.isEmpty()) {
			throw new IllegalStateException("WEBHOOK_SECRET ausente: defina no ambiente (gere com "
					+ "python -c \"import secrets; print(secrets.token_urlsafe(48))\") e suba de novo");
		}
		this.segredo = segredo.getBytes(StandardCharsets.UTF_8);
		if (this.segredo.length < MINIMO_BYTES) {
			throw new IllegalStateException(
					"WEBHOOK_SECRET curto demais: precisa de pelo menos " + MINIMO_BYTES + " bytes");
		}
		this.evolutionUrl = evolutionUrl.replaceAll("/+$", "");
		this.evolutionKey = evolutionKey;
		this.botUrl = botUrl == null ? "" : botUrl.replaceAll("/+$", "");
	}

	public String token(String instancia) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(segredo, "HmacSHA256"));
			byte[] digest = mac.doFinal(instancia.getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("HMAC indisponível");
		}
	}

	/** Comparação em tempo constante. */
	public boolean tokenConfere(String instancia, String token) {
		if (token == null) {
			return false;
		}
		return MessageDigest.isEqual(token(instancia).getBytes(StandardCharsets.UTF_8),
				token.getBytes(StandardCharsets.UTF_8));
	}

	/** Aponta o webhook da instância para a URL dela neste bot (idempotente). Falha só vira log; nunca lança. */
	public boolean sincronizar(String instancia) {
		try {
			if (botUrl.isEmpty()) {
				log.error("BOT_URL_INTERNA vazio: o webhook da instância {} não foi configurado", instancia);
				return false;
			}
			var webhook = Map.of("enabled", true, "url",
					botUrl + "/webhook/evolution/" + instancia + "/" + token(instancia), "byEvents", false, "base64",
					false, "events", EVENTOS);
			String corpo = json.writeValueAsString(Map.of("webhook", webhook));
			var pedido = HttpRequest.newBuilder(URI.create(evolutionUrl + "/webhook/set/" + instancia))
				.timeout(TIMEOUT)
				.header("apikey", evolutionKey)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(corpo, StandardCharsets.UTF_8))
				.build();
			var r = http.send(pedido, HttpResponse.BodyHandlers.discarding());
			if (r.statusCode() < 200 || r.statusCode() >= 300) {
				// Sem o corpo: a resposta da Evolution pode ecoar a URL, que leva o token
				log.error("Webhook da instância {} não sincronizado: a Evolution respondeu {}", instancia,
						r.statusCode());
				return false;
			}
			log.info("Webhook da instância {} sincronizado", instancia);
			return true;
		}
		catch (Exception e) {
			if (e instanceof InterruptedException) {
				Thread.currentThread().interrupt();
			}
			log.error("Webhook da instância {} não sincronizado: {}", instancia, e.getClass().getSimpleName());
			return false;
		}
	}
}
