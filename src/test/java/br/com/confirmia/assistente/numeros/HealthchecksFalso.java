package br.com.confirmia.assistente.numeros;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * O healthchecks simulado no loopback (spec 07, D10): registra metodo, caminho, content-type e corpo de cada ping.
 * A URL tem um segredo no caminho ({@link #SEGREDO}), que nunca pode aparecer no log. Uma instancia por JVM.
 */
public final class HealthchecksFalso {

	public static final String SEGREDO = "hc-segredo-7f3a9c1e5b";

	public record Ping(String metodo, String caminho, String contentType, String corpo) {
	}

	private static HealthchecksFalso unico;

	public static synchronized HealthchecksFalso compartilhado() {
		if (unico == null) {
			unico = new HealthchecksFalso();
		}
		return unico;
	}

	private final HttpServer servidor;
	private final String url;
	private final List<Ping> pings = new CopyOnWriteArrayList<>();
	private volatile int status = 200;
	private volatile String modo = "";
	private volatile int epoca;

	private HealthchecksFalso() {
		try {
			servidor = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), 0), 0);
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
		servidor.setExecutor(Executors.newCachedThreadPool(r -> {
			var t = new Thread(Propaga.run(r), "healthchecks-falso");
			t.setDaemon(true);
			return t;
		}));
		servidor.createContext("/", this::receber);
		servidor.start();
		url = "http://127.0.0.1:" + servidor.getAddress().getPort() + "/" + SEGREDO;
	}

	public String url() {
		return url;
	}

	public void zerar() {
		epoca++;
		pings.clear();
		status = 200;
		modo = "";
	}

	/** O status HTTP das proximas respostas (200 padrao; 500 para o healthchecks fora do ar). */
	public void status(int valor) {
		status = valor;
	}

	/** "derrubar": le o pedido e fecha o socket sem resposta (a queda que o cliente ve como erro de rede). */
	public void modo(String valor) {
		modo = valor;
	}

	public List<Ping> pings() {
		return new ArrayList<>(pings);
	}

	private void receber(HttpExchange ex) throws IOException {
		try {
			String corpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			pings.add(new Ping(ex.getRequestMethod(), ex.getRequestURI().getPath(),
					ex.getRequestHeaders().getFirst("Content-Type"), corpo));
			if ("derrubar".equals(modo)) {
				return;
			}
			byte[] ok = "OK".getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(status, ok.length);
			ex.getResponseBody().write(ok);
		}
		finally {
			ex.close();
		}
	}
}
