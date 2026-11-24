package br.com.confirmia.assistente.painel;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.ClienteAnthropic;
import br.com.confirmia.assistente.base.tempo.PrazoTotal;
import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.numeros.evolution.ClienteHttp;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os modelos da Models API da Anthropic para o painel (agentes.modelos_disponiveis, :340-380): {@code GET /v1/models}
 * com a chave no cabeçalho, seguindo {@code has_more} com {@code after_id}, prazo total de 10 s e cache de 1 h pelo
 * Clock. Falha, timeout ou lista vazia dão a lista de reserva e nunca entram no cache. A chave e o corpo da resposta
 * nunca vão para o log (só o nome do tipo da exceção).
 */
@Component
public class ClienteAnthropicModelos {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final Duration PRAZO = Duration.ofSeconds(10);
	private static final Duration VALIDADE_DO_CACHE = Duration.ofHours(1);
	private static final int MAXIMO_DE_PAGINAS = 100;
	private static final int MAXIMO_DO_CORPO = 8 * 1024 * 1024;

	/** Usada quando a Models API não responde: o painel continua oferecendo os modelos conhecidos. */
	public static final List<Map<String, String>> MODELOS_RESERVA = List.of(modelo("claude-sonnet-5", "Claude Sonnet 5"),
			modelo("claude-opus-5-5", "Claude Opus 5.5"), modelo("claude-opus-5", "Claude Opus 5"),
			modelo("claude-haiku-4-5", "Claude Haiku 4.5"), modelo("claude-fable-5-1", "Claude Fable 5.1"));

	private record Cache(Instant em, List<Map<String, String>> modelos) {
	}

	private final String url;
	private final Segredos segredos;
	private final Clock relogio;
	private final ClienteAnthropic anthropic;
	// O prazo de 10 s é de PrazoTotal, e o do socket fica um pouco acima; as retentativas são as do ClienteAnthropic
	private final CloseableHttpClient http = ClienteHttp.criar(PRAZO.plusSeconds(2));
	private final JsonMapper json = JsonMapper.builder().build();
	private volatile Cache cache;

	ClienteAnthropicModelos(@Value("${assistente.anthropic.url:https://api.anthropic.com}") String url, Segredos segredos,
			Clock relogio, ClienteAnthropic anthropic) {
		this.anthropic = anthropic;
		this.url = url.replaceAll("/+$", "");
		this.segredos = segredos;
		this.relogio = relogio;
	}

	@PreDestroy
	void fechar() throws java.io.IOException {
		http.close();
	}

	private static Map<String, String> modelo(String id, String nome) {
		var m = new LinkedHashMap<String, String>();
		m.put("id", id);
		m.put("nome", nome);
		return m;
	}

	public List<Map<String, String>> modelos() {
		Cache guardado = cache;
		Instant agora = Instant.now(relogio);
		if (guardado != null && Duration.between(guardado.em(), agora).compareTo(VALIDADE_DO_CACHE) < 0) {
			return guardado.modelos();
		}
		String chave = segredos.anthropicApiKey();
		if (chave == null || chave.isBlank()) {
			log.warn("Falha ao listar os modelos da Anthropic: sem chave");
			return reserva();
		}
		var pedidoAtual = new java.util.concurrent.atomic.AtomicReference<HttpGet>();
		List<Map<String, String>> lista;
		try {
			lista = PrazoTotal.executar(PRAZO, () -> listar(chave, pedidoAtual), () -> {
				HttpGet corrente = pedidoAtual.get();
				if (corrente != null) {
					corrente.abort();
				}
			});
		}
		catch (Exception falha) {
			log.warn("Falha ao listar os modelos da Anthropic: {}", falha.getClass().getSimpleName());
			return reserva();
		}
		if (lista.isEmpty()) {
			return reserva();
		}
		cache = new Cache(agora, lista);
		return lista;
	}

	private static List<Map<String, String>> reserva() {
		return new ArrayList<>(MODELOS_RESERVA);
	}

	private record Pagina(int status, Map<String, String> cabecalhos, JsonNode corpo) {
	}

	/**
	 * Uma página da Models API com a política de retentativa do ClienteAnthropic (spec 18b, D10 b; o {@code max_retries=2} do SDK):
	 * 408, 409, 429, 5xx e erro de conexão, com o retry-after limitado a 60 s. Esgotada ou num 4xx, falha e a lista cai na reserva.
	 */
	private JsonNode buscarPagina(String chave, String depois, java.util.concurrent.atomic.AtomicReference<HttpGet> pedidoAtual)
			throws Exception {
		for (int tentativa = 0;; tentativa++) {
			boolean ultima = tentativa >= anthropic.retentativas();
			var pedido = new HttpGet(URI.create(url + "/v1/models"
					+ (depois == null ? "" : "?after_id=" + URLEncoder.encode(depois, StandardCharsets.UTF_8))));
			pedido.addHeader("x-api-key", chave);
			pedido.addHeader("anthropic-version", "2023-06-01");
			pedido.addHeader("accept", "application/json");
			pedidoAtual.set(pedido);
			Pagina pagina;
			try {
				pagina = http.execute(pedido, resposta -> {
					var cabecalhos = new java.util.HashMap<String, String>();
					for (var h : resposta.getHeaders()) {
						cabecalhos.putIfAbsent(h.getName().toLowerCase(java.util.Locale.ROOT), h.getValue());
					}
					int codigo = resposta.getCode();
					if (codigo < 200 || codigo >= 300 || resposta.getEntity() == null) {
						return new Pagina(codigo, cabecalhos, null);
					}
					if (resposta.getEntity().getContentLength() > MAXIMO_DO_CORPO) {
						throw new IllegalStateException("corpo");
					}
					return new Pagina(codigo, cabecalhos, json.readTree(EntityUtils.toString(resposta.getEntity(), StandardCharsets.UTF_8)));
				});
			}
			catch (java.io.IOException semResposta) {
				// Se o prazo total estourou, a thread foi interrompida: não tenta de novo
				if (ultima || Thread.currentThread().isInterrupted()) {
					throw semResposta;
				}
				anthropic.dormir(ClienteAnthropic.backoff(tentativa));
				continue;
			}
			if (pagina.corpo() != null) {
				return pagina.corpo();
			}
			if (ultima || !ClienteAnthropic.deveRepetir(pagina.status(), pagina.cabecalhos())) {
				throw new IllegalStateException("status");
			}
			anthropic.dormir(anthropic.esperaDaRetentativa(pagina.cabecalhos(), tentativa));
		}
	}

	private List<Map<String, String>> listar(String chave, java.util.concurrent.atomic.AtomicReference<HttpGet> pedidoAtual)
			throws Exception {
		var modelos = new ArrayList<Map<String, String>>();
		String depois = null;
		for (int pagina = 0; pagina < MAXIMO_DE_PAGINAS; pagina++) {
			JsonNode corpo = buscarPagina(chave, depois, pedidoAtual);
			JsonNode dados = corpo.get("data");
			if (dados == null || !dados.isArray()) {
				throw new IllegalStateException("formato");
			}
			for (JsonNode item : dados) {
				JsonNode id = item.get("id");
				if (id == null || !id.isString()) {
					throw new IllegalStateException("formato");
				}
				JsonNode exibicao = item.get("display_name");
				String nome = exibicao != null && exibicao.isString() && !exibicao.asString().isEmpty()
						? exibicao.asString() : id.asString();
				modelos.add(modelo(id.asString(), nome));
			}
			JsonNode temMais = corpo.get("has_more");
			JsonNode ultimo = corpo.get("last_id");
			if (temMais == null || !temMais.isBoolean() || !temMais.booleanValue() || ultimo == null || !ultimo.isString()
					|| ultimo.asString().equals(depois)) {
				return modelos;
			}
			depois = ultimo.asString();
		}
		return modelos;
	}
}
