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

import br.com.confirmia.assistente.nucleo.PrazoTotal;
import br.com.confirmia.assistente.nucleo.Segredos;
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
	static final List<Map<String, String>> MODELOS_RESERVA = List.of(modelo("claude-sonnet-5", "Claude Sonnet 5"),
			modelo("claude-opus-5-5", "Claude Opus 5.5"), modelo("claude-opus-5", "Claude Opus 5"),
			modelo("claude-haiku-4-5", "Claude Haiku 4.5"), modelo("claude-fable-5-1", "Claude Fable 5.1"));

	private record Cache(Instant em, List<Map<String, String>> modelos) {
	}

	private final String url;
	private final Segredos segredos;
	private final Clock relogio;
	// Sem reaproveitar conexão nem repetir: o prazo de 10 s é de PrazoTotal, e o do socket fica um pouco acima
	private final CloseableHttpClient http = ClienteHttp.criar(PRAZO.plusSeconds(2));
	private final JsonMapper json = JsonMapper.builder().build();
	private volatile Cache cache;

	ClienteAnthropicModelos(@Value("${assistente.anthropic.url:https://api.anthropic.com}") String url, Segredos segredos,
			Clock relogio) {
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

	private List<Map<String, String>> listar(String chave, java.util.concurrent.atomic.AtomicReference<HttpGet> pedidoAtual)
			throws Exception {
		var modelos = new ArrayList<Map<String, String>>();
		String depois = null;
		for (int pagina = 0; pagina < MAXIMO_DE_PAGINAS; pagina++) {
			var pedido = new HttpGet(URI.create(url + "/v1/models"
					+ (depois == null ? "" : "?after_id=" + URLEncoder.encode(depois, StandardCharsets.UTF_8))));
			pedido.addHeader("x-api-key", chave);
			pedido.addHeader("anthropic-version", "2023-06-01");
			pedido.addHeader("accept", "application/json");
			pedidoAtual.set(pedido);
			JsonNode corpo = http.execute(pedido, resposta -> {
				if (resposta.getCode() < 200 || resposta.getCode() >= 300 || resposta.getEntity() == null) {
					throw new IllegalStateException("status");
				}
				if (resposta.getEntity().getContentLength() > MAXIMO_DO_CORPO) {
					throw new IllegalStateException("corpo");
				}
				return json.readTree(EntityUtils.toString(resposta.getEntity(), StandardCharsets.UTF_8));
			});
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
