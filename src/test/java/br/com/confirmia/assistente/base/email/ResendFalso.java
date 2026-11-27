package br.com.confirmia.assistente.base.email;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** O Resend simulado (spec C, C2, D17): um servidor HTTP no loopback que guarda cada pedido; nada sai pela rede. Responde pelo {@link #status} (e demora {@link #atraso}); repetir a mesma Idempotency-Key não cria e-mail novo. */
final class ResendFalso implements AutoCloseable {

	record Pedido(String caminho, String autorizacao, String chave, String corpo) {
	}

	private final HttpServer servidor;
	private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
	private final Map<String, Boolean> chavesVistas = new ConcurrentHashMap<>();
	volatile int status = 200;
	volatile long atraso;

	ResendFalso() throws IOException {
		servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		servidor.createContext("/", this::atender);
		servidor.start();
	}

	String url() {
		return "http://127.0.0.1:" + servidor.getAddress().getPort();
	}

	List<Pedido> pedidos() {
		return pedidos;
	}

	/** Quantos e-mails distintos (por Idempotency-Key) o provedor aceitou. */
	int emailsCriados() {
		return chavesVistas.size();
	}

	private void atender(HttpExchange troca) throws IOException {
		String corpo = new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		String chave = troca.getRequestHeaders().getFirst("Idempotency-Key");
		pedidos.add(new Pedido(troca.getRequestURI().getPath(), troca.getRequestHeaders().getFirst("Authorization"), chave, corpo));
		if (atraso > 0) {
			try {
				Thread.sleep(atraso);
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
		if (status >= 200 && status < 300 && chave != null) {
			chavesVistas.put(chave, true);
		}
		byte[] resposta = (status < 300 ? "{\"id\":\"id-falso-1\"}" : "{\"name\":\"validation_error\",\"message\":\"mensagem-que-nao-vai-para-o-log\"}")
				.getBytes(StandardCharsets.UTF_8);
		troca.getResponseHeaders().add("Content-Type", "application/json");
		try {
			troca.sendResponseHeaders(status, resposta.length);
			troca.getResponseBody().write(resposta);
		}
		catch (IOException clienteSaiu) {
			// o cliente desistiu (prazo): normal no teste de demora
		}
		finally {
			troca.close();
		}
	}

	@Override
	public void close() {
		servidor.stop(0);
	}
}
