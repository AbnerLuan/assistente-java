package br.com.confirmia.assistente.painel;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/**
 * A API de modelos da Anthropic simulada (D2 da spec 05): um servidor HTTP de verdade no loopback (porta aleatória),
 * só com {@code GET /v1/models}. Exige o cabeçalho {@code x-api-key} igual a {@link #CHAVE}; sem ele, 401 (e fica
 * registrado em {@link #semChave()}). Pagina como a API de verdade: {@code has_more}, {@code last_id} e o pedido
 * seguinte com {@code after_id}. Uma instância só para a JVM; cada teste chama {@link #zerar()}.
 *
 * <p>
 * Falhas ({@link #falhar}): "500" (corpo que ecoa a chave), "403", "nao_json" (200 com HTML), "vazio" (200 sem corpo),
 * "derrubar" (fecha o socket sem resposta), "invalida" (200 com {@code data} que não é lista). {@link #atrasar} faz o
 * servidor demorar antes de responder (timeout). {@link #falharNaPagina} derruba só o enésimo pedido.
 */
public final class AnthropicFalsa {

	public static final String CHAVE = "chave-anthropic-falsa-0123456789";

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static AnthropicFalsa unica;

	public static synchronized AnthropicFalsa compartilhada() {
		if (unica == null) {
			unica = new AnthropicFalsa();
		}
		return unica;
	}

	/** URL de uma porta em que ninguém escuta: conexão recusada. */
	public static String urlFechada() {
		try (var s = new ServerSocket(0, 1, InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }))) {
			return "http://127.0.0.1:" + s.getLocalPort();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	public record Modelo(String id, String displayName) {
	}

	/** Um passo do roteiro de status (spec 18b, CA18.14): o proximo pedido com a chave certa responde com este status (200 = normal). */
	public record Passo(int status, String retryAfter) {

		public static Passo status(int status) {
			return new Passo(status, null);
		}

		public static Passo ok() {
			return new Passo(200, null);
		}
	}

	public record Pedido(String metodo, String caminho, String consulta, Map<String, String> headers) {

		public String header(String nome) {
			return headers.get(nome.toLowerCase());
		}

		public String parametro(String nome) {
			if (consulta == null) {
				return null;
			}
			for (String par : consulta.split("&")) {
				int i = par.indexOf('=');
				if (i > 0 && par.substring(0, i).equals(nome)) {
					return URLDecoder.decode(par.substring(i + 1), StandardCharsets.UTF_8);
				}
			}
			return null;
		}
	}

	private final HttpServer servidor;
	private final String url;
	private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
	private final List<String> estranhas = new CopyOnWriteArrayList<>();
	private final List<String> semChave = new CopyOnWriteArrayList<>();
	private final List<Modelo> modelos = new CopyOnWriteArrayList<>();
	private final AtomicInteger contador = new AtomicInteger();
	private final ConcurrentLinkedDeque<Passo> passos = new ConcurrentLinkedDeque<>();
	private volatile String falha;
	private volatile long atraso;
	private volatile int porPagina = 1000;
	private volatile int paginaQueFalha;
	private volatile int epoca;

	private AnthropicFalsa() {
		try {
			servidor = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), 0), 0);
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
		servidor.setExecutor(Executors.newCachedThreadPool(r -> {
			var t = new Thread(r, "anthropic-falsa");
			t.setDaemon(true);
			return t;
		}));
		servidor.createContext("/", this::receber);
		servidor.start();
		url = "http://127.0.0.1:" + servidor.getAddress().getPort();
	}

	public String url() {
		return url;
	}

	public void zerar() {
		epoca++;
		pedidos.clear();
		estranhas.clear();
		semChave.clear();
		modelos.clear();
		contador.set(0);
		falha = null;
		passos.clear();
		atraso = 0;
		porPagina = 1000;
		paginaQueFalha = 0;
	}

	public void modelos(Modelo... lista) {
		modelos.clear();
		modelos.addAll(List.of(lista));
	}

	public void falhar(String modo) {
		falha = modo;
	}

	/** Os proximos pedidos (com a chave certa) respondem estes status, em ordem; acabado o roteiro, vale o comportamento normal. */
	public void roteiro(Passo... lista) {
		passos.clear();
		passos.addAll(List.of(lista));
	}

	public void atrasar(long milissegundos) {
		atraso = milissegundos;
	}

	public void porPagina(int n) {
		porPagina = n;
	}

	/** O enésimo pedido (a partir de 1) responde 500; os outros, normalmente. */
	public void falharNaPagina(int n) {
		paginaQueFalha = n;
	}

	public List<Pedido> pedidos() {
		return new ArrayList<>(pedidos);
	}

	public List<String> estranhas() {
		return new ArrayList<>(estranhas);
	}

	public List<String> semChave() {
		return new ArrayList<>(semChave);
	}

	private void receber(HttpExchange ex) throws IOException {
		try {
			tratar(ex);
		}
		catch (Throwable erro) {
			try {
				ex.sendResponseHeaders(500, -1);
			}
			catch (Throwable ignorado) {
				// o cliente já foi embora (timeout)
			}
		}
		finally {
			ex.close();
		}
	}

	private void tratar(HttpExchange ex) throws Exception {
		ex.getRequestBody().readAllBytes();
		var headers = new LinkedHashMap<String, String>();
		ex.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), v.getFirst()));
		String caminho = ex.getRequestURI().getPath();
		var pedido = new Pedido(ex.getRequestMethod(), caminho, ex.getRequestURI().getRawQuery(), headers);
		pedidos.add(pedido);
		int numero = contador.incrementAndGet();
		if (!"GET".equals(pedido.metodo()) || !"/v1/models".equals(caminho)) {
			estranhas.add(pedido.metodo() + " " + caminho);
			responder(ex, 404, "{\"type\":\"error\"}", "application/json");
			return;
		}
		// a chave do contexto dos testes do atendimento (a mesma da falsa de mensagens) tambem vale: o ClienteAnthropicModelos usa uma so
		String enviada = headers.get("x-api-key");
		if (!CHAVE.equals(enviada) && !br.com.confirmia.assistente.agentes.PonteDasFalsas.anthropicChave().equals(enviada)) {
			semChave.add(caminho);
			responder(ex, 401, "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\"}}", "application/json");
			return;
		}
		Passo passo = passos.poll();
		if (passo != null && passo.status() != 200) {
			if (passo.retryAfter() != null) {
				ex.getResponseHeaders().add("retry-after", passo.retryAfter());
			}
			responder(ex, passo.status(), "{\"type\":\"error\",\"error\":{\"type\":\"roteiro\"}}", "application/json");
			return;
		}
		int minhaEpoca = epoca;
		if (atraso > 0) {
			Thread.sleep(atraso);
			if (minhaEpoca != epoca) {
				return; // o teste que pediu isto já acabou
			}
		}
		if (paginaQueFalha == numero) {
			responder(ex, 500, "{\"type\":\"error\"}", "application/json");
			return;
		}
		String modo = falha;
		if (modo != null) {
			falhaDeModo(ex, modo);
			return;
		}
		String depoisDe = pedido.parametro("after_id");
		int inicio = 0;
		if (depoisDe != null) {
			for (int i = 0; i < modelos.size(); i++) {
				if (modelos.get(i).id().equals(depoisDe)) {
					inicio = i + 1;
				}
			}
		}
		int fim = Math.min(modelos.size(), inicio + porPagina);
		var dados = new ArrayList<Map<String, Object>>();
		for (Modelo m : modelos.subList(inicio, fim)) {
			var item = new LinkedHashMap<String, Object>();
			item.put("type", "model");
			item.put("id", m.id());
			item.put("display_name", m.displayName());
			item.put("created_at", "2026-01-01T00:00:00Z");
			dados.add(item);
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("data", dados);
		corpo.put("has_more", fim < modelos.size());
		corpo.put("first_id", dados.isEmpty() ? null : dados.getFirst().get("id"));
		corpo.put("last_id", dados.isEmpty() ? null : dados.getLast().get("id"));
		responder(ex, 200, JSON.writeValueAsString(corpo), "application/json");
	}

	private void falhaDeModo(HttpExchange ex, String modo) throws IOException {
		switch (modo) {
			case "500" -> responder(ex, 500, "{\"type\":\"error\",\"error\":{\"message\":\"falha com a chave " + CHAVE
					+ "\"}}", "application/json");
			case "403" -> responder(ex, 403, "{\"type\":\"error\",\"error\":{\"type\":\"permission_error\"}}",
					"application/json");
			case "nao_json" -> responder(ex, 200, "<html>bad gateway</html>", "text/html");
			case "vazio" -> responder(ex, 200, "", "application/json");
			case "invalida" -> responder(ex, 200, "{\"data\":\"x\",\"has_more\":false}", "application/json");
			case "derrubar" -> ex.close();
			default -> throw new IllegalStateException("modo de falha desconhecido: " + modo);
		}
	}

	private static void responder(HttpExchange ex, int status, String corpo, String tipo) throws IOException {
		byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().add("Content-Type", tipo);
		ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			ex.getResponseBody().write(bytes);
		}
	}
}
