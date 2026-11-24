package br.com.confirmia.assistente.numeros.evolution;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import tools.jackson.databind.ObjectMapper;

import br.com.confirmia.assistente.base.http.ClienteHttp;
import br.com.confirmia.assistente.base.seguranca.TokensDoWebhook;

/**
 * Token HMAC por instância e a sincronização do webhook da Evolution (numeros.py: validar_segredo, token,
 * sincronizar_webhook). O controller checa o perfil antes de chamar.
 */
@Component
public class WebhookDosNumeros implements TokensDoWebhook {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	static final int MINIMO_BYTES = 32;
	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private static final List<String> EVENTOS = List.of("MESSAGES_UPSERT", "CONNECTION_UPDATE", "QRCODE_UPDATED");

	private final byte[] segredo;
	private final String evolutionUrl;
	private final String evolutionKey;
	private final String botUrl;
	private final CloseableHttpClient http = ClienteHttp.criar(TIMEOUT);
	private final ObjectMapper json = new ObjectMapper();

	WebhookDosNumeros(br.com.confirmia.assistente.base.config.Segredos segredos,
			@Value("${assistente.evolution-url:}") String evolutionUrl,
			@Value("${assistente.evolution-key:}") String evolutionKey,
			@Value("${assistente.bot-url-interna-url:}") String botUrl) {
		// Derruba a subida; o valor nunca entra na mensagem
		String segredo = segredos.webhookSecret();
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
		this.botUrl = botUrl == null ? "" : botUrl.strip().replaceAll("/+$", "");
	}

	@PreDestroy
	void fechar() throws java.io.IOException {
		http.close();
	}

	@Override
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
			var pedido = new HttpPost(URI.create(evolutionUrl + "/webhook/set/" + instancia));
			pedido.addHeader("apikey", evolutionKey);
			pedido.setEntity(new StringEntity(corpo, ContentType.APPLICATION_JSON));
			int status = http.execute(pedido, resposta -> resposta.getCode());
			if (status < 200 || status >= 300) {
				// Sem o corpo: a resposta da Evolution pode ecoar a URL, que leva o token
				log.error("Webhook da instância {} não sincronizado: a Evolution respondeu {}", instancia, status);
				return false;
			}
			log.info("Webhook da instância {} sincronizado", instancia);
			return true;
		}
		catch (Exception e) {
			log.error("Webhook da instância {} não sincronizado: {}", instancia, e.getClass().getSimpleName());
			return false;
		}
	}
}
