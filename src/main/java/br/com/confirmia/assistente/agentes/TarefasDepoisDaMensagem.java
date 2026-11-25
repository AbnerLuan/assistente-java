package br.com.confirmia.assistente.agentes;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.SoNoPerfil;

/**
 * As {@code BackgroundTasks} do FastAPI (D8, D11): o que roda depois da resposta, numa thread virtual, fora do lock da conversa.
 * Extração e resumo da mesma mensagem rodam em sequência (uma tarefa); mensagens diferentes rodam em paralelo. Os testes esperam
 * por {@link #aguardar()}, que inclui o que uma tarefa agendar. Só existe no PESSOAL.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class TarefasDepoisDaMensagem {

	private static final Logger log = LoggerFactory.getLogger(TarefasDepoisDaMensagem.class);
	private static final Duration LIMITE_DA_ESPERA = Duration.ofMinutes(2);

	private final AtomicInteger pendentes = new AtomicInteger();
	private final Object monitor = new Object();

	/** Roda a tarefa agora, em outra thread. Nenhuma exceção sai dela. */
	public void agendar(Runnable tarefa) {
		pendentes.incrementAndGet();
		try {
			Thread.ofVirtual().name("depois-da-mensagem").start(ContextoDoCliente.propagar(() -> {
				try {
					tarefa.run();
				}
				catch (Throwable erro) {
					log.error("Falha numa tarefa depois da mensagem", erro);
				}
				finally {
					terminou();
				}
			}));
		}
		catch (RuntimeException recusada) {
			terminou();
			throw recusada;
		}
	}

	private void terminou() {
		if (pendentes.decrementAndGet() == 0) {
			synchronized (monitor) {
				monitor.notifyAll();
			}
		}
	}

	/** Bloqueia até acabarem todas as tarefas (a extração, o resumo e o POST ao serviço), no máximo 2 minutos. */
	public void aguardar() {
		long limite = System.nanoTime() + LIMITE_DA_ESPERA.toNanos();
		synchronized (monitor) {
			while (pendentes.get() > 0) {
				long resta = limite - System.nanoTime();
				if (resta <= 0) {
					log.warn("{} tarefa(s) depois da mensagem não terminaram em {}", pendentes.get(), LIMITE_DA_ESPERA);
					return;
				}
				try {
					TimeUnit.NANOSECONDS.timedWait(monitor, Math.min(resta, TimeUnit.MILLISECONDS.toNanos(200)));
				}
				catch (InterruptedException interrompida) {
					Thread.currentThread().interrupt();
					return;
				}
			}
		}
	}
}
