package br.com.confirmia.assistente.atendimento;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

/**
 * O servidor do loopback da empresa falsa (spec 13a, D17): HTTP (v1) ou HTTPS com certificado sintético (v2). Guarda cada pedido
 * (método, alvo, cabeçalhos, corpo), responde por uma {@link Acao} de roteiro e sabe fazer o que o httpx.MockTransport fazia e mais:
 * atraso, silêncio, corpo em pedaços, corpo gotejado, status arbitrário, redirecionamento e conexão cortada no meio.
 */
public final class ServidorFalso implements AutoCloseable {

	public record Requisicao(String metodo, String alvo, Map<String, List<String>> cabecalhos, byte[] corpo) {

		public String header(String nome) {
			var v = cabecalhos.get(nome.toLowerCase());
			return v == null || v.isEmpty() ? null : v.getFirst();
		}

		public String texto() {
			return new String(corpo, StandardCharsets.UTF_8);
		}

		public String caminho() {
			int i = alvo.indexOf('?');
			return i < 0 ? alvo : alvo.substring(0, i);
		}
	}

	@FunctionalInterface
	public interface Acao {

		void tratar(Troca troca) throws Exception;
	}

	/** Uma troca em curso: o pedido guardado e as formas de responder. */
	public final class Troca {

		private final HttpExchange ex;
		public final Requisicao pedido;

		Troca(HttpExchange ex, Requisicao pedido) {
			this.ex = ex;
			this.pedido = pedido;
		}

		public void responder(int status, byte[] corpo) throws IOException {
			ex.getResponseHeaders().add("Content-Type", "application/json");
			ex.sendResponseHeaders(status, corpo.length == 0 ? -1 : corpo.length);
			if (corpo.length > 0) {
				ex.getResponseBody().write(corpo);
			}
			ex.close();
		}

		public void responder(int status, String corpo) throws IOException {
			responder(status, corpo.getBytes(StandardCharsets.UTF_8));
		}

		public void responder(int status) throws IOException {
			responder(status, new byte[0]);
		}

		/** A resposta leva {@code Connection: close}: o cliente abre outra conexão no pedido seguinte. */
		public void fecharDepois() {
			ex.getResponseHeaders().add("Connection", "close");
		}

		public void redirecionar(int status, String destino) throws IOException {
			ex.getResponseHeaders().add("Location", destino);
			ex.sendResponseHeaders(status, -1);
			ex.close();
		}

		/** Corpo em pedaços (chunked) de {@code tamanho} bytes, com {@code intervaloMs} entre eles; para quando o cliente fecha. */
		public int gotejar(int status, byte[] corpo, int tamanho, long intervaloMs) {
			int escritos = 0;
			try {
				ex.getResponseHeaders().add("Content-Type", "application/json");
				ex.sendResponseHeaders(status, 0);
				var saida = ex.getResponseBody();
				for (int i = 0; i < corpo.length; i += tamanho) {
					saida.write(corpo, i, Math.min(tamanho, corpo.length - i));
					saida.flush();
					escritos++;
					if (intervaloMs > 0) {
						Thread.sleep(intervaloMs);
					}
				}
				ex.close();
			}
			catch (IOException | InterruptedException clienteFechou) {
				ex.close();
			}
			return escritos;
		}

		/** Promete {@code prometido} bytes, entrega só {@code entregue} e derruba a conexão. */
		public void cortarNoMeio(int prometido, byte[] entregue) {
			try {
				ex.sendResponseHeaders(200, prometido);
				ex.getResponseBody().write(entregue);
				ex.getResponseBody().flush();
			}
			catch (IOException ignorada) {
				// o cliente pode ter ido embora
			}
			try {
				ex.getResponseBody().close();
			}
			catch (IOException | RuntimeException esperado) {
				// "insufficient bytes written": a conexão cai, que é o que se quer
			}
			ex.close();
		}

		/** Nunca responde: segura a conexão até {@link ServidorFalso#zerar()} ou {@code limiteS}. */
		public void calar(long limiteS) throws InterruptedException {
			liberarSilencio.await(limiteS, TimeUnit.SECONDS);
			ex.close();
		}

		public InputStream corpoCru() {
			return ex.getRequestBody();
		}
	}

	private volatile HttpServer servidor;
	private final List<Requisicao> pedidos = new CopyOnWriteArrayList<>();
	private final AtomicInteger emCurso = new AtomicInteger();
	private final AtomicInteger maxEmCurso = new AtomicInteger();
	private volatile Acao acao;
	private volatile CountDownLatch liberarSilencio = new CountDownLatch(1);
	private final boolean https;
	private final String keystore;
	private volatile int portaAtual;
	private volatile boolean ativo;

	public ServidorFalso(boolean https, String keystore) {
		this(https, keystore, 0);
	}

	/** Numa porta dada (0 = qualquer): o teste de "recusa e depois aceita" sobe o servidor numa porta que estava fechada. */
	public ServidorFalso(boolean https, String keystore, int porta) {
		this.https = https;
		this.keystore = keystore;
		criar(porta);
	}

	private void criar(int porta) {
		try {
			var endereco = new InetSocketAddress(InetAddress.getLoopbackAddress(), porta);
			HttpServer novo;
			if (https) {
				var s = HttpsServer.create(endereco, 128);
				s.setHttpsConfigurator(new HttpsConfigurator(TlsDeTeste.doServidor(keystore)));
				novo = s;
			}
			else {
				novo = HttpServer.create(endereco, 128);
			}
			novo.createContext("/", this::despachar);
			novo.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
			novo.start();
			servidor = novo;
			ativo = true;
			portaAtual = novo.getAddress().getPort();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** Para de escutar (e derruba as conexões abertas): o próximo connect é recusado. A porta fica reservada para {@link #religar()}. */
	public synchronized void parar() {
		if (ativo) {
			servidor.stop(0);
			ativo = false;
		}
	}

	/** Volta a escutar na mesma porta. */
	public synchronized void religar() {
		if (!ativo) {
			criar(portaAtual);
		}
	}

	private void despachar(HttpExchange ex) throws IOException {
		var cab = new LinkedHashMap<String, List<String>>();
		ex.getRequestHeaders().forEach((k, v) -> cab.put(k.toLowerCase(), new ArrayList<>(v)));
		var corpo = new ByteArrayOutputStream();
		Acao a = acao;
		ex.getRequestBody().transferTo(corpo);
		var req = new Requisicao(ex.getRequestMethod(), ex.getRequestURI().getRawPath()
				+ (ex.getRequestURI().getRawQuery() == null ? "" : "?" + ex.getRequestURI().getRawQuery()), cab, corpo.toByteArray());
		pedidos.add(req);
		int agora = emCurso.incrementAndGet();
		maxEmCurso.accumulateAndGet(agora, Math::max);
		try {
			if (a == null) {
				ex.sendResponseHeaders(404, -1);
				ex.close();
				return;
			}
			a.tratar(new Troca(ex, req));
		}
		catch (Exception erro) {
			ex.close();
		}
		finally {
			emCurso.decrementAndGet();
		}
	}

	public void acao(Acao nova) {
		this.acao = nova;
	}

	public int porta() {
		return portaAtual;
	}

	public String url() {
		return (https ? "https" : "http") + "://127.0.0.1:" + porta();
	}

	public List<Requisicao> pedidos() {
		return new ArrayList<>(pedidos);
	}

	public int maximoSimultaneo() {
		return maxEmCurso.get();
	}

	public int emCurso() {
		return emCurso.get();
	}

	/** Volta ao zero: sem pedidos, sem roteiro, e solta quem estava calado. */
	public void zerar() {
		liberarSilencio.countDown();
		liberarSilencio = new CountDownLatch(1);
		pedidos.clear();
		acao = null;
		maxEmCurso.set(0);
	}

	@Override
	public void close() {
		liberarSilencio.countDown();
		parar();
	}

	/** Uma porta do loopback fechada (nada escuta nela). */
	public static int portaFechada() {
		try (var s = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			return s.getLocalPort();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
