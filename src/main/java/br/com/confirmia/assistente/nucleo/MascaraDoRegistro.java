package br.com.confirmia.assistente.nucleo;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.springframework.jdbc.core.simple.JdbcClient;

/** STUB da spec 18b (D6): o mascarar_segredos do Python. Ainda nao implementado. */
public class MascaraDoRegistro {

	public static final List<String> VARIAVEIS_SECRETAS = List.of("WEBHOOK_SECRET", "EVOLUTION_KEY", "AUTHENTICATION_API_KEY",
			"ANTHROPIC_API_KEY", "ADMIN_PASSWORD", "JWT_SECRET", "PAINEL_MASTER_SECRET", "CENTRAL_TOKEN",
			"ATENDIMENTO_LLM_AUTH_VALOR", "ATENDIMENTO_GATEWAY_CLIENT_SECRET", "ATENDIMENTO_GATEWAY_CHAVE",
			"ATENDIMENTO_GATEWAY_RETORNO_TOKEN", "POSTGRES_PASSWORD", "HC_NUMEROS_URL");
	public static final List<String> SUFIXOS_DE_SEGREDO = List.of("_SECRET", "_PASSWORD", "_TOKEN", "_API_KEY", "_AUTH_VALOR");
	public static final int MINIMO_DO_SEGREDO = 8;
	public static final Duration RECARGA_DOS_TOKENS = Duration.ofSeconds(60);

	/**
	 * @param ambiente o ambiente lido a cada chamada de {@link #mascarar} (em producao, System.getenv())
	 * @param tokenDaInstancia o token HMAC do webhook de uma instancia (WebhookDosNumeros.token)
	 * @param monotonico o relogio da recarga de 60 s dos tokens dos numeros
	 */
	public MascaraDoRegistro(Map<String, String> ambiente, Function<String, String> tokenDaInstancia, Monotonico monotonico) {
		throw new UnsupportedOperationException("spec 18b: MascaraDoRegistro ainda nao implementada");
	}

	public String mascarar(String texto) {
		throw new UnsupportedOperationException("spec 18b: mascarar ainda nao implementado");
	}

	/** Recarrega os tokens de webhook dos numeros (SELECT instancia FROM numero); falha mantem a lista anterior. */
	public void recarregarTokens(JdbcClient jdbc) {
		throw new UnsupportedOperationException("spec 18b: recarregarTokens ainda nao implementado");
	}
}
