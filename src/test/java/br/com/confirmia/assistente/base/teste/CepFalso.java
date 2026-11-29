package br.com.confirmia.assistente.base.teste;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Um ViaCEP falso no loopback (spec D, D1): {@code 01001000} existe (endereço sintético), qualquer outro CEP "não existe" ({@code {"erro": true}}), e o teste pode mandá-lo responder
 * {@code 500}, demorar ou devolver lixo. Nenhum pedido sai da máquina.
 */
public final class CepFalso implements AutoCloseable {

	public static final String CEP_EXISTENTE = "01001000";

	private final HttpServer servidor;
	private final List<String> pedidos = new CopyOnWriteArrayList<>();
	private volatile int statusFixo;
	private volatile String corpoFixo = "";
	private volatile long demora;
	private volatile boolean gotejar;

	public CepFalso() {
		try {
			servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			servidor.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> {
				var t = new Thread(r, "cep-falso");
				t.setDaemon(true);
				return t;
			}));
			servidor.createContext("/", this::tratar);
			servidor.start();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	public String urlBase() {
		return "http://127.0.0.1:" + servidor.getAddress().getPort();
	}

	public void reiniciar() {
		statusFixo = 0;
		corpoFixo = "";
		demora = 0;
		gotejar = false;
		pedidos.clear();
	}

	public void responderSempreCom(int status, String corpo) {
		this.statusFixo = status;
		this.corpoFixo = corpo;
	}

	public void demorar(long milissegundos) {
		this.demora = milissegundos;
	}

	/** Responde 200 e pinga um byte por segundo por 8 s: cada leitura chega a tempo, o total não. */
	public void gotejar(boolean ligado) {
		this.gotejar = ligado;
	}

	public List<String> pedidos() {
		return List.copyOf(pedidos);
	}

	@Override
	public void close() {
		servidor.stop(0);
	}

	private void tratar(HttpExchange troca) throws IOException {
		pedidos.add(troca.getRequestURI().getPath());
		try {
			if (demora > 0) {
				Thread.sleep(demora);
			}
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
			return;
		}
		if (gotejar) {
			try {
				troca.getResponseHeaders().add("Content-Type", "application/json");
				troca.sendResponseHeaders(200, 0);
				var saida = troca.getResponseBody();
				for (int i = 0; i < 8; i++) {
					saida.write(' ');
					saida.flush();
					Thread.sleep(1000);
				}
			}
			catch (IOException | InterruptedException clienteSaiu) {
				// o prazo estourou do lado de lá
			}
			finally {
				troca.close();
			}
			return;
		}
		int status = 200;
		String corpo;
		if (statusFixo != 0) {
			status = statusFixo;
			corpo = corpoFixo;
		}
		else if (troca.getRequestURI().getPath().startsWith("/" + CEP_EXISTENTE + "/")) {
			corpo = "{\"cep\":\"01001-000\",\"logradouro\":\"Praça Sintética\",\"bairro\":\"Centro Teste\",\"localidade\":\"Cidade de Teste\",\"uf\":\"SP\",\"ibge\":\"3550308\"}";
		}
		else {
			corpo = "{\"erro\":\"true\"}";
		}
		byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
		try {
			troca.getResponseHeaders().add("Content-Type", "application/json");
			troca.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
			if (bytes.length > 0) {
				try (var saida = troca.getResponseBody()) {
					saida.write(bytes);
				}
			}
		}
		catch (IOException clienteSaiu) {
			// o prazo estourou do lado de lá
		}
		finally {
			troca.close();
		}
	}
}
