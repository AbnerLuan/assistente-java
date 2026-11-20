package br.com.confirmia.assistente.agentes;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.JsonLoads;
import br.com.confirmia.assistente.nucleo.Segredos;
import br.com.confirmia.assistente.numeros.evolution.ClienteHttp;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O cliente da Anthropic por HTTP cru (D2): {@code POST {assistente.anthropic.url}/v1/messages} com o corpo montado em árvore
 * Jackson e a resposta lida como árvore, para os blocos voltarem idênticos. Reproduz o comportamento do {@code anthropic==1.8.0}
 * do Python ({@code _base_client.py:792-905}): 2 retentativas, {@code x-should-retry}, {@code retry-after-ms}/{@code retry-after}
 * (acima de 0 e no máximo 60 s) ou backoff de 0,5 x 2^n com jitter, timeout por etapa. O erro final é um
 * {@link ErroDaAnthropic} só com status e tipo.
 *
 * <p>
 * Trava absoluta (D15): no profile de teste ({@code assistente.sem-rede}) a URL fora do loopback derruba a subida.
 */
@Component
public class ClienteAnthropic {

	/** O Python não tem teto; 32 MiB é folgado acima de qualquer resposta legítima (max_tokens 4000) e protege a memória. */
	static final int TETO_DO_CORPO = 32 * 1024 * 1024;
	private static final int RETENTATIVAS = 2;
	private static final double ESPERA_INICIAL = 0.5;
	private static final double ESPERA_MAXIMA = 8.0;
	/**
	 * Divergência do SDK, por decisão do dono (docs/pendencias.md): o anthropic==1.8.0 limita o retry-after a 4.294.967 s;
	 * aqui o teto é 60 s, para não segurar o lock da conversa por dias. Vale para retry-after-ms, retry-after em segundos e data HTTP.
	 */
	private static final double RETRY_AFTER_MAXIMO = 60.0;
	private static final Pattern REAL_DO_PYTHON = Pattern.compile("(?i)[+-]?(?:(?:\\d+(?:_\\d+)*)(?:\\.(?:\\d+(?:_\\d+)*)?)?"
			+ "|\\.\\d+(?:_\\d+)*)(?:e[+-]?\\d+(?:_\\d+)*)?|[+-]?(?:inf|infinity|nan)");
	private static final Pattern TIPO_SEGURO = Pattern.compile("[A-Za-z0-9_.-]{1,64}");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final String url;
	private final Segredos segredos;
	private final Espera espera;
	private final Clock relogio;
	private final CloseableHttpClient http;

	ClienteAnthropic(@Value("${assistente.anthropic.url:https://api.anthropic.com}") String url,
			@Value("${assistente.anthropic.timeout:120s}") Duration timeout, Segredos segredos, Espera espera, Clock relogio,
			Environment ambiente) {
		TravaDeRede.conferir("assistente.anthropic.url", url, ambiente);
		this.url = url.replaceAll("/+$", "");
		this.segredos = segredos;
		this.espera = espera;
		this.relogio = relogio;
		this.http = ClienteHttp.criar(timeout, 1000);
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	/** Uma chamada a {@code /v1/messages}: devolve a resposta (JSON) ou lança. */
	public JsonNode criar(JsonNode corpo) throws IOException {
		String chave = segredos.anthropicApiKey();
		if (chave == null || chave.isBlank()) {
			throw new IllegalStateException("ANTHROPIC_API_KEY ausente");
		}
		byte[] bytes = JSON.writeValueAsBytes(corpo);
		for (int tentativa = 0;; tentativa++) {
			boolean ultima = tentativa >= RETENTATIVAS;
			Resposta resposta;
			try {
				resposta = enviar(chave, bytes);
			}
			catch (IOException semResposta) {
				// Conexão recusada, timeout, conexão derrubada: o SDK tenta de novo (APIConnectionError/APITimeoutError)
				if (ultima) {
					throw semResposta;
				}
				espera.dormir(backoff(tentativa));
				continue;
			}
			if (resposta.status() >= 200 && resposta.status() < 300) {
				return lerResposta(resposta);
			}
			if (ultima || !deveRepetir(resposta)) {
				throw new ErroDaAnthropic(resposta.status(), tipoDoErro(resposta.corpo()));
			}
			espera.dormir(esperaDaRetentativa(resposta, tentativa));
		}
	}

	private record Resposta(int status, Map<String, String> cabecalhos, byte[] corpo) {
	}

	private Resposta enviar(String chave, byte[] corpo) throws IOException {
		var pedido = new HttpPost(URI.create(url + "/v1/messages"));
		pedido.setHeader("x-api-key", chave);
		pedido.setHeader("anthropic-version", "2023-06-01");
		pedido.setEntity(new ByteArrayEntity(corpo, ContentType.create("application/json")));
		try (var resposta = http.executeOpen(null, pedido, null)) {
			var cabecalhos = new HashMap<String, String>();
			for (Header h : resposta.getHeaders()) {
				cabecalhos.putIfAbsent(h.getName().toLowerCase(Locale.ROOT), h.getValue());
			}
			byte[] lido = new byte[0];
			if (resposta.getEntity() != null) {
				try (var conteudo = resposta.getEntity().getContent()) {
					lido = conteudo.readNBytes(TETO_DO_CORPO + 1);
				}
				if (lido.length > TETO_DO_CORPO) {
					// Acima do teto o corpo não vale (e não vai a log nenhum): falha da chamada, como erro de rede
					throw new IOException("resposta da Anthropic acima do teto");
				}
			}
			return new Resposta(resposta.getCode(), cabecalhos, lido);
		}
	}

	/** {@code _should_retry}: o cabeçalho manda; senão 408, 409, 429 e 5xx. */
	private static boolean deveRepetir(Resposta r) {
		String cabecalho = r.cabecalhos().get("x-should-retry");
		if ("true".equals(cabecalho)) {
			return true;
		}
		if ("false".equals(cabecalho)) {
			return false;
		}
		int s = r.status();
		return s == 408 || s == 409 || s == 429 || s >= 500;
	}

	/** {@code _calculate_retry_timeout}: o que a API pede, se passar de 0, senão o backoff com jitter. */
	private Duration esperaDaRetentativa(Resposta r, int tentativa) {
		Double pedido = retryAfter(r.cabecalhos());
		if (pedido != null && pedido > 0) {
			return Duration.ofMillis(Math.round(Math.min(pedido, RETRY_AFTER_MAXIMO) * 1000));
		}
		return backoff(tentativa);
	}

	private static Duration backoff(int tentativa) {
		double segundos = Math.min(ESPERA_INICIAL * Math.pow(2.0, Math.min(tentativa, 1000)), ESPERA_MAXIMA);
		double jitter = 1 - 0.25 * ThreadLocalRandom.current().nextDouble();
		return Duration.ofNanos(Math.round(segundos * jitter * 1_000_000_000L));
	}

	/** {@code _parse_retry_after_header}: milissegundos, depois segundos (real aceito), depois data HTTP. */
	private Double retryAfter(Map<String, String> cabecalhos) {
		Double ms = real(cabecalhos.get("retry-after-ms"));
		if (ms != null) {
			return ms / 1000;
		}
		String retry = cabecalhos.get("retry-after");
		Double segundos = real(retry);
		if (segundos != null) {
			return segundos;
		}
		if (retry == null) {
			return null;
		}
		try {
			ZonedDateTime data = ZonedDateTime.parse(retry.strip(), DateTimeFormatter.RFC_1123_DATE_TIME);
			return (double) (data.toEpochSecond() - Instant.now(relogio).getEpochSecond());
		}
		catch (RuntimeException naoEData) {
			return null;
		}
	}

	/** O {@code float(x)} do Python; null se não converte. */
	private static Double real(String texto) {
		if (texto == null) {
			return null;
		}
		String limpo = texto.strip();
		if (!REAL_DO_PYTHON.matcher(limpo).matches()) {
			return null;
		}
		String normal = limpo.replace("_", "").toLowerCase(Locale.ROOT);
		if (normal.endsWith("nan")) {
			return Double.NaN;
		}
		if (normal.endsWith("inf") || normal.endsWith("infinity")) {
			return normal.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
		}
		return Double.parseDouble(normal);
	}

	/** O {@code error.type} da resposta de erro, se for um nome simples; nunca o corpo. */
	private static String tipoDoErro(byte[] corpo) {
		try {
			JsonNode tipo = JsonLoads.ler(corpo).path("error").path("type");
			if (tipo.isString() && TIPO_SEGURO.matcher(tipo.asString()).matches()) {
				return tipo.asString();
			}
		}
		catch (RuntimeException semJson) {
			// corpo que não é JSON: o tipo fica desconhecido
		}
		return "desconhecido";
	}

	/** Um 200 só vale com {@code content} em lista e {@code usage} presente; o resto é resposta inválida (sem o corpo). */
	private static JsonNode lerResposta(Resposta r) {
		JsonNode no;
		try {
			no = JsonLoads.ler(r.corpo());
		}
		catch (RuntimeException invalido) {
			throw new ErroDaAnthropic(r.status(), "resposta_invalida");
		}
		if (!no.isObject() || !no.path("content").isArray() || !no.path("usage").isObject()) {
			throw new ErroDaAnthropic(r.status(), "resposta_invalida");
		}
		return no;
	}
}
