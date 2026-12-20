package br.com.confirmia.assistente.canal.meta;

import java.net.URI;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Segredos;

/**
 * A configuração do canal oficial da Meta (spec META, D11). Os segredos de app ({@code META_APP_SECRET}, {@code META_WEBHOOK_VERIFY_TOKEN},
 * {@code META_CHAVE_CIFRA}) vêm crus pelo {@link Segredos}; nenhuma mensagem de erro daqui leva valor de segredo.
 * Trava absoluta (CAMETA.15): no profile {@code test}, {@code assistente.meta.graph-url} só pode ser o loopback; senão a subida falha.
 */
@Component
public class MetaProperties {

	private final boolean ativo;
	private final String graphUrl;
	private final String graphVersao;
	private final Segredos segredos;

	MetaProperties(Environment ambiente, Segredos segredos, @Value("${assistente.meta.ativo:false}") boolean ativo,
			@Value("${assistente.meta.graph-url:https://graph.facebook.com}") String graphUrl,
			@Value("${assistente.meta.graph-versao:v27.0}") String graphVersao) {
		if (ambiente.acceptsProfiles(Profiles.of("test")) && !loopback(graphUrl)) {
			throw new IllegalStateException("assistente.meta.graph-url fora do loopback no profile test: nenhum teste fala com a Meta de verdade "
					+ "(use http://127.0.0.1:<porta>)");
		}
		this.ativo = ativo;
		this.graphUrl = graphUrl.strip().replaceAll("/+$", "");
		this.graphVersao = graphVersao.strip();
		this.segredos = segredos;
	}

	static boolean loopback(String url) {
		try {
			String host = URI.create(url.strip()).getHost();
			return "127.0.0.1".equals(host) || "localhost".equals(host);
		}
		catch (IllegalArgumentException invalida) {
			return false;
		}
	}

	public boolean ativo() {
		return ativo;
	}

	/** A base da Graph API, sem barra final. */
	public String graphUrl() {
		return graphUrl;
	}

	public String graphVersao() {
		return graphVersao;
	}

	/** A base com a versão: {@code https://graph.facebook.com/v27.0}. */
	public String graphBase() {
		return graphUrl + "/" + graphVersao;
	}

	public String appId() {
		return segredos.metaAppId();
	}

	public String appSecret() {
		return segredos.metaAppSecret();
	}

	public String webhookVerifyToken() {
		return segredos.metaWebhookVerifyToken();
	}

	/** A chave AES-256 da cifra dos tokens (32 bytes em Base64 no {@code .env}); lança sem citar o valor se faltar ou for inválida. */
	public byte[] chaveDeCifra() {
		String base64 = segredos.metaChaveCifra();
		if (base64 == null || base64.isBlank()) {
			throw new IllegalStateException("META_CHAVE_CIFRA não está definida");
		}
		byte[] chave;
		try {
			chave = Base64.getDecoder().decode(base64.strip());
		}
		catch (IllegalArgumentException invalida) {
			throw new IllegalStateException("META_CHAVE_CIFRA não é Base64 válido");
		}
		if (chave.length != 32) {
			throw new IllegalStateException("META_CHAVE_CIFRA deve ter 32 bytes (AES-256)");
		}
		return chave;
	}
}
