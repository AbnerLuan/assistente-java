package br.com.confirmia.assistente.agentes;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.confirmia.assistente.agentes.ServidorLoopback.Pedido;
import br.com.confirmia.assistente.agentes.ServidorLoopback.Resp;

/**
 * O serviço do cliente (destino SERVICO, D11) no loopback, com permite_rede_interna=1 nos testes. Responde pelo modo
 * configurado e registra cada pedido. Uma instância por JVM; cada teste chama {@link #zerar()}.
 */
final class ServicoDoCerebro {

	/** Segredo sintético do cabeçalho do serviço: nunca pode ir ao log nem a outro corpo (CA10.17). */
	static final String SEGREDO_DO_CABECALHO = "Bearer segredo-do-servico-3b7e1c";

	private static ServicoDoCerebro unico;

	static synchronized ServicoDoCerebro compartilhado() {
		if (unico == null) {
			unico = new ServicoDoCerebro();
		}
		return unico;
	}

	private final ServidorLoopback servidor;
	private volatile Resp resposta = Resp.json(200, "{\"ok\":true}");
	private volatile CountDownLatch segurar;
	private final AtomicInteger entradas = new AtomicInteger();

	private ServicoDoCerebro() {
		servidor = new ServidorLoopback("servico-do-cerebro", this::tratar);
	}

	/** A URL do hook, com caminho. */
	String hook() {
		return servidor.url() + "/hook";
	}

	String base() {
		return servidor.url();
	}

	void zerar() {
		liberar();
		servidor.zerar();
		resposta = Resp.json(200, "{\"ok\":true}");
		segurar = null;
		entradas.set(0);
	}

	void responder(int status, String corpo) {
		resposta = Resp.json(status, corpo);
	}

	void responderTexto(int status, String tipo, String corpo) {
		resposta = Resp.de(status, tipo, corpo.getBytes(StandardCharsets.UTF_8));
	}

	void responderVazio(int status) {
		resposta = new Resp(status, java.util.Map.of(), new byte[0], ServidorLoopback.Modo.NORMAL);
	}

	void redirecionar() {
		resposta = new Resp(302, java.util.Map.of("Location", base() + "/outro"), new byte[0], ServidorLoopback.Modo.NORMAL);
	}

	void silencio() {
		resposta = Resp.silencio();
	}

	void derrubar() {
		resposta = Resp.derrubar();
	}

	/** Os pedidos ficam parados (dentro do POST) até {@link #liberar()}; depois respondem pelo modo configurado. */
	void segurar() {
		segurar = new CountDownLatch(1);
	}

	void liberar() {
		var s = segurar;
		if (s != null) {
			s.countDown();
		}
	}

	boolean aguardarEntrada(int n) {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < limite) {
			if (entradas.get() >= n) {
				return true;
			}
			try {
				Thread.sleep(10);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return entradas.get() >= n;
	}

	List<Pedido> pedidos() {
		return servidor.pedidos();
	}

	private Resp tratar(Pedido p) throws Exception {
		entradas.incrementAndGet();
		var s = segurar;
		if (s != null && !s.await(40, TimeUnit.SECONDS)) {
			throw new IllegalStateException("serviço retido e nunca liberado (teste travado)");
		}
		return resposta;
	}
}
