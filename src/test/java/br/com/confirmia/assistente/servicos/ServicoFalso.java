package br.com.confirmia.assistente.servicos;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * O serviço do cliente simulado (CA05.12), um servidor HTTP de verdade no loopback (porta aleatória). O caminho escolhe
 * o comportamento:
 * <ul>
 * <li>{@code /ok} (e qualquer caminho não listado): 200 {@code {"reply":"pong"}};</li>
 * <li>{@code /status/N}: responde N com o corpo {@code falhou};</li>
 * <li>{@code /redirect/N}: N (301, 302, 307, 308) com {@code Location: /destino}; {@code /destino}: 200 {@code destino};</li>
 * <li>{@code /grande}: 200 com 3.000.000 de "é"; {@code /emoji}: 5.000 emojis; {@code /bytes/N}: N letras "a";</li>
 * <li>{@code /binario}: bytes que não são UTF-8; {@code /vazio}: 204; {@code /cookie}: 200 com Set-Cookie;</li>
 * <li>{@code /lento}: 1,2 s antes de responder 200;</li>
 * <li>{@code /silencio}: lê o pedido e nunca responde (até {@link #zerar()} ou 30 s);</li>
 * <li>{@code /gotejar}: manda os cabeçalhos e 1 byte a cada 500 ms (cada leitura chega a tempo; só o prazo total pega);</li>
 * <li>{@code /derrubar}: lê o pedido e fecha o socket sem responder.</li>
 * </ul>
 * Registra todos os pedidos. Uma instância por JVM; cada teste chama {@link #zerar()}. "Conexão recusada" é
 * {@link #urlFechada()}.
 */
public final class ServicoFalso {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static ServicoFalso unico;

	public static synchronized ServicoFalso compartilhado() {
		if (unico == null) {
			unico = new ServicoFalso();
		}
		return unico;
	}

	/** URL (sem caminho) de uma porta em que ninguém escuta: conexão recusada. */
	public static String urlFechada() {
		try (var s = new java.net.ServerSocket(0, 1, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
			return "http://127.0.0.1:" + s.getLocalPort();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	public record Pedido(String metodo, String caminho, Map<String, String> headers, String corpo) {

		public String header(String nome) {
			return headers.get(nome.toLowerCase());
		}

		public JsonNode json() {
			return JSON.readTree(corpo);
		}
	}

	private final HttpServer servidor;
	private final String url;
	private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
	private volatile int epoca;

	private ServicoFalso() {
		try {
			servidor = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), 0), 0);
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
		servidor.setExecutor(Executors.newCachedThreadPool(r -> {
			var t = new Thread(Propaga.run(r), "servico-falso");
			t.setDaemon(true);
			return t;
		}));
		servidor.createContext("/", this::receber);
		servidor.start();
		url = "http://127.0.0.1:" + servidor.getAddress().getPort();
	}

	/** A base, sem barra no fim: {@code http://127.0.0.1:porta}. */
	public String url() {
		return url;
	}

	public String url(String caminho) {
		return url + caminho;
	}

	public void zerar() {
		epoca++;
		pedidos.clear();
	}

	public List<Pedido> pedidos() {
		return new ArrayList<>(pedidos);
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
				// o cliente já foi embora
			}
		}
		finally {
			ex.close();
		}
	}

	private void tratar(HttpExchange ex) throws Exception {
		String corpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		var headers = new LinkedHashMap<String, String>();
		ex.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), v.getFirst()));
		String caminho = ex.getRequestURI().getPath();
		pedidos.add(new Pedido(ex.getRequestMethod(), caminho, headers, corpo));
		int minhaEpoca = epoca;
		if (caminho.startsWith("/status/")) {
			responder(ex, Integer.parseInt(caminho.substring(8)), "falhou", "text/plain; charset=utf-8");
		}
		else if (caminho.startsWith("/redirect/")) {
			ex.getResponseHeaders().add("Location", "/destino");
			responder(ex, Integer.parseInt(caminho.substring(10)), "movido", "text/plain; charset=utf-8");
		}
		else if (caminho.startsWith("/bytes/")) {
			responder(ex, 200, "a".repeat(Integer.parseInt(caminho.substring(7))), "text/plain; charset=utf-8");
		}
		else {
			switch (caminho) {
				case "/destino" -> responder(ex, 200, "destino", "text/plain; charset=utf-8");
				case "/grande" -> responder(ex, 200, "é".repeat(3_000_000), "text/plain; charset=utf-8");
				case "/emoji" -> responder(ex, 200, "🎉".repeat(5000), "text/plain; charset=utf-8");
				case "/binario" -> {
					byte[] bytes = {(byte) 0xFF, (byte) 0xFE, 0x00, 'l', 'i', 'x', 'o'};
					ex.getResponseHeaders().add("Content-Type", "application/octet-stream");
					ex.sendResponseHeaders(200, bytes.length);
					ex.getResponseBody().write(bytes);
				}
				case "/vazio" -> ex.sendResponseHeaders(204, -1);
				case "/cookie" -> {
					ex.getResponseHeaders().add("Set-Cookie", "sess=abc");
					responder(ex, 200, "ok", "text/plain; charset=utf-8");
				}
				case "/lento" -> {
					Thread.sleep(1200);
					responder(ex, 200, "{\"reply\":\"devagar\"}", "application/json");
				}
				case "/silencio" -> esperar(minhaEpoca);
				case "/gotejar" -> {
					ex.getResponseHeaders().add("Content-Type", "text/plain");
					ex.sendResponseHeaders(200, 1_000_000);
					long limite = System.nanoTime() + 30_000_000_000L;
					try {
						while (minhaEpoca == epoca && System.nanoTime() < limite) {
							ex.getResponseBody().write('x');
							ex.getResponseBody().flush();
							Thread.sleep(500);
						}
					}
					catch (IOException clienteFoiEmbora) {
						// o cliente desistiu (prazo total): era o esperado
					}
				}
				case "/derrubar" -> ex.close();
				default -> responder(ex, 200, "{\"reply\":\"pong\"}", "application/json");
			}
		}
	}

	private void esperar(int minhaEpoca) throws InterruptedException {
		long limite = System.nanoTime() + 30_000_000_000L;
		while (minhaEpoca == epoca && System.nanoTime() < limite) {
			Thread.sleep(50);
		}
	}

	private static void responder(HttpExchange ex, int status, String corpo, String tipo) throws IOException {
		byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().add("Content-Type", tipo);
		boolean semCorpo = status == 204 || status == 304 || bytes.length == 0;
		ex.sendResponseHeaders(status, semCorpo ? -1 : bytes.length);
		if (!semCorpo) {
			ex.getResponseBody().write(bytes);
		}
	}
}
