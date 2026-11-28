package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.net.URI;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.config.Segredos;

/**
 * A configuração do Asaas (spec A, D11 e D13): as chaves {@code assistente.cobranca.asaas.ativo} e {@code assistente.cobranca.webhook.ativo} (desligadas por padrão), a URL (sem
 * padrão: obrigatória quando ligado), o {@code User-Agent}, o prazo, e os limites do webhook. {@code ASAAS_API_KEY} e {@code ASAAS_WEBHOOK_TOKEN} vêm crus pelo {@link Segredos}.
 * <b>Na subida</b> com o Asaas ligado: sem chave, sem URL, ou chave de sandbox com a URL de produção (e o contrário), a aplicação não sobe, e a mensagem cita só o prefixo da chave,
 * nunca a chave (garantia 4).
 */
@Component
@NoPerfilAtendimento
public class ConfigDoAsaas {

	static final String PREFIXO_DO_SANDBOX = "$aact_hmlg_";
	static final String PREFIXO_DE_PRODUCAO = "$aact_prod_";

	private final boolean ativo;
	private final String url;
	private final String chave;
	private final String userAgent;
	private final Duration prazo;
	private final boolean webhookAtivo;
	private final String webhookToken;
	private final int corpoMaximo;
	private final Duration prazoDoReprocesso;
	private final int tentativas;

	ConfigDoAsaas(Segredos segredos, @Value("${assistente.cobranca.asaas.ativo:false}") boolean ativo, @Value("${assistente.cobranca.asaas.url:}") String url,
			@Value("${assistente.cobranca.asaas.user-agent:DeuRetorno/1}") String userAgent, @Value("${assistente.cobranca.asaas.prazo:10s}") Duration prazo,
			@Value("${assistente.cobranca.webhook.ativo:false}") boolean webhookAtivo,
			@Value("${assistente.cobranca.webhook.corpo-maximo:65536}") int corpoMaximo,
			@Value("${assistente.cobranca.webhook.reprocesso.prazo:10m}") Duration prazoDoReprocesso,
			@Value("${assistente.cobranca.webhook.reprocesso.tentativas:5}") int tentativas) {
		this.ativo = ativo;
		this.url = url.strip().replaceAll("/+$", "");
		String lida = segredos.asaasApiKey();
		this.chave = lida == null ? "" : lida.strip();
		this.userAgent = userAgent.strip();
		this.prazo = prazo;
		this.webhookAtivo = webhookAtivo;
		String token = segredos.asaasWebhookToken();
		this.webhookToken = token == null ? "" : token;
		this.corpoMaximo = corpoMaximo;
		this.prazoDoReprocesso = prazoDoReprocesso;
		this.tentativas = tentativas;
		if (webhookAtivo && !ativo) {
			throw new IllegalStateException(
					"assistente.cobranca.webhook.ativo está ligado, mas assistente.cobranca.asaas.ativo não: o webhook precisa ler a cobrança no Asaas");
		}
		if (ativo) {
			conferir();
		}
	}

	private void conferir() {
		if (chave.isEmpty()) {
			throw new IllegalStateException("assistente.cobranca.asaas.ativo está ligado, mas ASAAS_API_KEY não foi definida");
		}
		if (url.isEmpty()) {
			throw new IllegalStateException("assistente.cobranca.asaas.ativo está ligado, mas assistente.cobranca.asaas.url não foi definida");
		}
		try {
			if (URI.create(url).getHost() == null) {
				throw new IllegalArgumentException("sem host");
			}
		}
		catch (IllegalArgumentException invalida) {
			throw new IllegalStateException("assistente.cobranca.asaas.url não é uma URL válida");
		}
		if (!"/v3".equals(URI.create(url).getPath())) {
			// Sem o /v3 todo GET volta 404; a URL certa termina em /v3 (https://api.asaas.com/v3 ou https://api-sandbox.asaas.com/v3)
			throw new IllegalStateException("assistente.cobranca.asaas.url deve terminar em /v3");
		}
		boolean urlDoSandbox = url.contains("sandbox");
		boolean urlDeProducao = url.contains("api.asaas.com");
		boolean chaveDoSandbox = chave.startsWith(PREFIXO_DO_SANDBOX);
		boolean chaveDeProducao = chave.startsWith(PREFIXO_DE_PRODUCAO);
		if (urlDeProducao && chaveDoSandbox) {
			throw new IllegalStateException("A chave do Asaas é do sandbox (prefixo " + PREFIXO_DO_SANDBOX + "), mas a URL é a de produção");
		}
		if (urlDoSandbox && chaveDeProducao) {
			throw new IllegalStateException("A chave do Asaas é de produção (prefixo " + PREFIXO_DE_PRODUCAO + "), mas a URL é a do sandbox");
		}
	}

	public boolean ativo() {
		return ativo;
	}

	/** A URL base da API, sem barra final. */
	String url() {
		return url;
	}

	/** A chave da API: só vai ao cabeçalho {@code access_token}. */
	String chave() {
		return chave;
	}

	String userAgent() {
		return userAgent;
	}

	Duration prazo() {
		return prazo;
	}

	public boolean webhookAtivo() {
		return webhookAtivo;
	}

	/** O token do webhook (vazio se não definido: então toda chamada é recusada). */
	public byte[] webhookToken() {
		return webhookToken.getBytes(java.nio.charset.StandardCharsets.UTF_8);
	}

	public int corpoMaximo() {
		return corpoMaximo;
	}

	public Duration prazoDoReprocesso() {
		return prazoDoReprocesso;
	}

	public int tentativas() {
		return tentativas;
	}
}
