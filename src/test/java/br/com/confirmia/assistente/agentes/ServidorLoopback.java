package br.com.confirmia.assistente.agentes;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * Base dos servidores falsos da spec 10 (Anthropic, serviço do cliente, transcritor): um HTTP de verdade no loopback, porta
 * efêmera, que registra todo pedido e responde pelo {@link Tratador}. TRAVA ABSOLUTA (D15): só escuta em 127.0.0.1.
 */
final class ServidorLoopback {

	static final JsonMapper JSON = JsonMapper.builder().build();

	record Pedido(String metodo, String caminho, Map<String, String> headers, byte[] corpo) {

		String header(String nome) {
			return headers.get(nome.toLowerCase());
		}

		String texto() {
			return new String(corpo, StandardCharsets.UTF_8);
		}

		JsonNode json() {
			return JSON.readTree(texto());
		}
	}

	enum Modo {
		NORMAL, SILENCIO, DERRUBAR
	}

	record Resp(int status, Map<String, String> headers, byte[] corpo, Modo modo) {

		static Resp json(int status, String json) {
			return new Resp(status, Map.of("Content-Type", "application/json"), json.getBytes(StandardCharsets.UTF_8),
					Modo.NORMAL);
		}

		static Resp de(int status, String tipo, byte[] corpo) {
			return new Resp(status, Map.of("Content-Type", tipo), corpo, Modo.NORMAL);
		}

		static Resp silencio() {
			return new Resp(0, Map.of(), new byte[0], Modo.SILENCIO);
		}

		static Resp derrubar() {
			return new Resp(0, Map.of(), new byte[0], Modo.DERRUBAR);
		}

		Resp com(String cabecalho, String valor) {
			var novo = new LinkedHashMap<>(headers);
			novo.put(cabecalho, valor);
			return new Resp(status, novo, corpo, modo);
		}
	}

	interface Tratador {

		Resp tratar(Pedido pedido) throws Exception;
	}

	/** URL (sem caminho) de uma porta em que ninguém escuta: conexão recusada. */
	static String urlFechada() {
		try (var s = new ServerSocket(0, 1, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
			return "http://127.0.0.1:" + s.getLocalPort();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private final HttpServer servidor;
	private final String url;
	private final Tratador tratador;
	private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
	private final AtomicInteger ativos = new AtomicInteger();
	private final AtomicInteger maximoAtivos = new AtomicInteger();
	private volatile int epoca;

	ServidorLoopback(String nome, Tratador tratador) {
		this.tratador = tratador;
		try {
			servidor = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), 0), 0);
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
		servidor.setExecutor(Executors.newCachedThreadPool(r -> {
			var t = new Thread(Propaga.run(r), nome);
			t.setDaemon(true);
			return t;
		}));
		servidor.createContext("/", this::receber);
		servidor.start();
		url = "http://127.0.0.1:" + servidor.getAddress().getPort();
	}

	String url() {
		return url;
	}

	int epoca() {
		return epoca;
	}

	void zerar() {
		epoca++;
		pedidos.clear();
		maximoAtivos.set(0);
	}

	List<Pedido> pedidos() {
		return new ArrayList<>(pedidos);
	}

	int maximoSimultaneo() {
		return maximoAtivos.get();
	}

	private void receber(HttpExchange ex) throws IOException {
		int agora = ativos.incrementAndGet();
		maximoAtivos.accumulateAndGet(agora, Math::max);
		try {
			var headers = new LinkedHashMap<String, String>();
			ex.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), v.getFirst()));
			var pedido = new Pedido(ex.getRequestMethod(), ex.getRequestURI().getPath(), headers,
					ex.getRequestBody().readAllBytes());
			pedidos.add(pedido);
			int minhaEpoca = epoca;
			Resp resp = tratador.tratar(pedido);
			if (minhaEpoca != epoca) {
				return; // o teste que provocou isto já acabou
			}
			switch (resp.modo()) {
				case SILENCIO -> {
					long limite = System.nanoTime() + 20_000_000_000L;
					while (minhaEpoca == epoca && System.nanoTime() < limite) {
						Thread.sleep(50);
					}
				}
				case DERRUBAR -> {
					// fecha o socket sem responder
				}
				case NORMAL -> {
					resp.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
					ex.sendResponseHeaders(resp.status(), resp.corpo().length == 0 ? -1 : resp.corpo().length);
					if (resp.corpo().length > 0) {
						ex.getResponseBody().write(resp.corpo());
					}
				}
			}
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
			ativos.decrementAndGet();
			ex.close();
		}
	}
}
