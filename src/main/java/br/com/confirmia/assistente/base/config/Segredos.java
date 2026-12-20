package br.com.confirmia.assistente.base.config;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Lê os segredos (ASAAS_API_KEY, ASAAS_WEBHOOK_TOKEN, JWT_SECRET, WEBHOOK_SECRET, ANTHROPIC_API_KEY, PAINEL_MASTER_SECRET, PAINEL_OUTRO_URL) da variável de ambiente CRUA, como o {@code os.getenv} do
 * Python. O {@code ${VAR}} do application.properties faria o Spring resolver placeholders DENTRO do valor (a senha mudaria,
 * e um placeholder sem resolução derrubaria a subida com o valor na mensagem da exceção).
 * Precedência: a variável de ambiente, quando existe (mesmo vazia, e aí a validação do chamador derruba a subida); a
 * propriedade {@code assistente.*} só quando a variável não existe (testes e desenvolvimento).
 */
@Component
public class Segredos {

	private final Environment ambiente;

	Segredos(Environment ambiente) {
		this.ambiente = ambiente;
	}

	public String jwtSecret() {
		return ler("JWT_SECRET", "assistente.jwt-secret");
	}

	public String webhookSecret() {
		return ler("WEBHOOK_SECRET", "assistente.webhook-secret");
	}

	public String anthropicApiKey() {
		return ler("ANTHROPIC_API_KEY", "assistente.anthropic-api-key");
	}

	/** Opcional (spec C, C2, D17): a chave da API do provedor de e-mail; nula quando não há variável nem propriedade, e então o carteiro fica desligado. */
	public String emailApiKey() {
		return ler("EMAIL_API_KEY", "assistente.email.api-key");
	}

	/** Opcional (spec C, C4, D7): o client id do OAuth do Google; nulo sem variável nem propriedade, e então o "Entrar com Google" não existe. */
	public String googleClientId() {
		return ler("GOOGLE_OAUTH_CLIENT_ID", "assistente.conta.google.client-id");
	}

	/** Opcional (spec C, C4, D7): o segredo do cliente OAuth do Google; só vai ao endpoint de token, nunca a log, resposta, prompt ou banco. */
	public String googleClientSecret() {
		return ler("GOOGLE_OAUTH_CLIENT_SECRET", "assistente.conta.google.client-secret");
	}

	/** Opcional (spec A, A2, D13): a chave da API do Asaas ({@code $aact_...}); crua, sem placeholder. Só vai ao cabeçalho {@code access_token}, nunca a log, resposta, prompt ou banco. */
	public String asaasApiKey() {
		return ler("ASAAS_API_KEY", "assistente.cobranca.asaas.api-key");
	}

	/** Opcional (spec A, A3, D11): o token que o Asaas manda no cabeçalho {@code asaas-access-token} do webhook; nunca a log, resposta ou banco. */
	public String asaasWebhookToken() {
		return ler("ASAAS_WEBHOOK_TOKEN", "assistente.cobranca.webhook.token");
	}

	/** Opcionais (spec META, D11): os segredos do app da Meta; nunca a log, resposta, prompt ou banco. */
	public String metaAppId() {
		return ler("META_APP_ID", "assistente.meta.app-id");
	}

	public String metaAppSecret() {
		return ler("META_APP_SECRET", "assistente.meta.app-secret");
	}

	public String metaWebhookVerifyToken() {
		return ler("META_WEBHOOK_VERIFY_TOKEN", "assistente.meta.webhook-verify-token");
	}

	/** A chave AES-256 (32 bytes em Base64) que cifra o token de cada número em numero_meta. */
	public String metaChaveCifra() {
		return ler("META_CHAVE_CIFRA", "assistente.meta.chave-cifra");
	}

	public String painelMasterSecret() {
		return ler("PAINEL_MASTER_SECRET", "assistente.painel-master-secret");
	}

	public String painelOutroUrl() {
		return ler("PAINEL_OUTRO_URL", "assistente.painel-outro-url");
	}

	/** CENTRAL_URL, CENTRAL_TOKEN e CENTRAL_NUMERO (spec 11a, D3): crus; o strip é do chamador (ConfigDaCentral). */
	public String centralUrl() {
		return ler("CENTRAL_URL", "assistente.central.url");
	}

	public String centralToken() {
		return ler("CENTRAL_TOKEN", "assistente.central-token");
	}

	public String centralNumero() {
		return ler("CENTRAL_NUMERO", "assistente.central.numero");
	}

	/** Null quando não há variável nem propriedade (ou a propriedade não resolve); nunca lança com o valor na mensagem. */
	private String ler(String variavel, String propriedade) {
		if (ambiente instanceof ConfigurableEnvironment configuravel) {
			Object crua = configuravel.getSystemEnvironment().get(variavel);
			if (crua != null) {
				return crua.toString();
			}
		}
		try {
			return ambiente.getProperty(propriedade);
		}
		catch (IllegalArgumentException placeholderSemResolucao) {
			return null;
		}
	}
}
