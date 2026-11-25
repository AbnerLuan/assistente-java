package br.com.confirmia.assistente.webhook;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * Ordem de chegada por conversa: dois webhooks da mesma conversa entram no lock na ordem em que chegaram. Sem a fila, as
 * consultas antes do lock disputam a conexão e poderiam inverter a ordem. Uma fila FIFO por (numero_id, jid) e uma thread por fila, um evento por vez; a entrada some do mapa
 * quando a fila esvazia. Uma exceção num evento não pára a fila.
 */
final class FilaDaConversa {

	private static final Logger log = LoggerFactory.getLogger(FilaDaConversa.class);

	private record Chave(long numeroId, String jid) {
	}

	private final Executor executor;
	private final Map<Chave, ArrayDeque<Runnable>> filas = new HashMap<>();
	private volatile boolean fechada;

	FilaDaConversa() {
		this(Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("fila-", 0).factory()));
	}

	FilaDaConversa(Executor executor) {
		this.executor = executor;
	}

	/** Desligamento (spec 18b, D9): o evento que chegar daqui em diante é recusado, como o de uma subida. */
	void fechar() {
		fechada = true;
	}

	/** Lança RuntimeException se o executor recusa a thread da fila (o evento então se perde, e o chamador loga). */
	void enfileirar(long numeroId, String jid, Runnable evento) {
		if (fechada) {
			throw new RejectedExecutionException("webhook em desligamento: evento recusado");
		}
		Chave chave = new Chave(numeroId, jid);
		boolean iniciar;
		synchronized (filas) {
			var fila = filas.get(chave);
			iniciar = fila == null;
			if (iniciar) {
				fila = new ArrayDeque<>();
				filas.put(chave, fila);
			}
			// Cada evento roda no cliente de quem o enfileirou, seja qual for a thread da fila (spec F2, D3)
			fila.add(ContextoDoCliente.propagar(evento));
		}
		if (iniciar) {
			try {
				executor.execute(() -> consumir(chave));
			}
			catch (RuntimeException recusada) {
				synchronized (filas) {
					filas.remove(chave);
				}
				throw recusada;
			}
		}
	}

	int quantas() {
		synchronized (filas) {
			return filas.size();
		}
	}

	private void consumir(Chave chave) {
		for (;;) {
			Runnable evento;
			ArrayDeque<Runnable> fila;
			synchronized (filas) {
				fila = filas.get(chave);
				evento = fila.peek();
			}
			try {
				evento.run();
			}
			catch (Throwable erro) {
				log.error("Falha num evento da fila da conversa", erro);
			}
			synchronized (filas) {
				fila.poll();
				if (fila.isEmpty()) {
					filas.remove(chave);
					return;
				}
			}
		}
	}
}
