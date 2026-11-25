package br.com.confirmia.assistente.canal;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import tools.jackson.databind.json.JsonMapper;

/**
 * O "digitando…" de uma conversa: uma thread virtual repete o pedido de presença enquanto o bloco roda, e {@link #close()} a
 * para e aborta o pedido em curso. Falha da Evolution só vira log em DEBUG.
 */
final class DigitandoEmLaco implements CanalDoNumero.Digitando {

	private static final Logger log = LoggerFactory.getLogger(DigitandoEmLaco.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	static final long DELAY_MS = 8000;

	private final String jid;
	private final String url;
	private final CloseableHttpClient http;
	private final PedidosDaEvolution pedidos;
	private final Monotonico monotonico;
	private final AtomicReference<HttpPost> atual = new AtomicReference<>();
	private volatile boolean fechado;
	private final Thread thread;
	/** O primeiro pedido saiu (ou está saindo): fechar logo depois dá a ele um instante para chegar, em vez de abortá-lo no ar. */
	private final CountDownLatch primeiro = new CountDownLatch(1);
	private volatile long primeiroEm;

	DigitandoEmLaco(String jid, String url, CloseableHttpClient http, PedidosDaEvolution pedidos, Monotonico monotonico) {
		this.jid = jid;
		this.url = url;
		this.http = http;
		this.pedidos = pedidos;
		this.monotonico = monotonico;
		this.thread = Thread.ofVirtual().name("digitando-", 0).start(ContextoDoCliente.propagar(this::laco));
	}

	private void laco() {
		var corpo = JSON.createObjectNode();
		corpo.put("number", jid);
		corpo.put("presence", "composing");
		corpo.put("delay", DELAY_MS);
		String json = JSON.writeValueAsString(corpo);
		while (!fechado) {
			long inicio = monotonico.nanos();
			if (primeiro.getCount() > 0) {
				primeiroEm = monotonico.nanos();
				primeiro.countDown();
			}
			try {
				PedidosDaEvolution.exigirSucesso(pedidos.postar(http, url, json, atual));
			}
			catch (Exception erro) {
				if (fechado) {
					return;
				}
				log.debug("Falha ao mandar 'digitando' para {}: {}", jid, erro.getClass().getSimpleName());
			}
			// Se voltou antes do delay (erro, Evolution que não segura), espera o resto: sem isso o laço martelaria
			long restoMs = DELAY_MS - (monotonico.nanos() - inicio) / 1_000_000;
			if (restoMs > 0) {
				try {
					Thread.sleep(restoMs);
				}
				catch (InterruptedException interrompido) {
					return;
				}
			}
		}
	}

	@Override
	public void close() {
		// Um bloco curto (a espera do "digitando" voltou na hora) não aborta o primeiro pedido antes de ele sair: espera-o começar
		// e lhe dá até 100 ms de chegada. Num bloco de segundos (o real) o pedido já saiu há muito e não há espera nenhuma
		try {
			if (primeiro.await(1, TimeUnit.SECONDS)) {
				long resta = 100_000_000L - (monotonico.nanos() - primeiroEm);
				if (resta > 0) {
					Thread.sleep(resta / 1_000_000, (int) (resta % 1_000_000));
				}
			}
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
		fechado = true;
		thread.interrupt();
		var pedido = atual.get();
		if (pedido != null) {
			pedido.abort();
		}
		try {
			thread.join();
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
	}
}
