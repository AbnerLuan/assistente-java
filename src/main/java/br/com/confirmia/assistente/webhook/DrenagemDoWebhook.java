package br.com.confirmia.assistente.webhook;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.server.context.WebServerGracefulShutdownLifecycle;
import org.springframework.context.ApplicationListener;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.PrazosDoDesligamento;

/**
 * O desligamento ordenado do webhook (spec 18b, D9): na fase do Tomcat gracioso, para de aceitar evento novo, espera as respostas em
 * curso (a chamada ao LLM, o sendText e a mensagem_enviada) até o prazo comum de 25 s e só então interrompe o que sobrou. O
 * {@code shutdownNow} direto do executor interrompia o envio no meio (garantia 9).
 */
@Component
class DrenagemDoWebhook implements SmartLifecycle, ApplicationListener<ContextClosedEvent> {

	private static final Logger log = LoggerFactory.getLogger(DrenagemDoWebhook.class);
	/** Folga para a drenagem terminar antes de o processador do ciclo de vida dar o prazo da fase por perdido. */
	private static final Duration FOLGA = Duration.ofMillis(500);

	private final ExecutorService executor;
	private final FilaDaConversa fila;
	private final ExecutorDoWebhook.ThreadsDoWebhook threads;
	private volatile boolean rodando;
	private volatile boolean fechando;

	DrenagemDoWebhook(@Qualifier("threadsDoWebhook") ExecutorService executor, FilaDaConversa fila,
			ExecutorDoWebhook.ThreadsDoWebhook threads) {
		this.executor = executor;
		this.fila = fila;
		this.threads = threads;
	}

	@Override
	public void start() {
		rodando = true;
	}

	/**
	 * O ContextClosedEvent sai antes de o ciclo de vida parar. Só ele diz que o contexto vai morrer: o Spring Test também para um
	 * contexto em cache que ficou sem uso (e o reinicia depois), e esse stop() não pode fechar a fila nem desligar o executor.
	 */
	@Override
	public void onApplicationEvent(ContextClosedEvent evento) {
		fechando = true;
	}

	@Override
	public void stop(Runnable depois) {
		if (!fechando) {
			depois.run();
			return;
		}
		// Em thread própria: a espera divide os mesmos 25 s do Tomcat gracioso, que está na mesma fase
		Thread.ofPlatform().name("drenagem-webhook").start(() -> {
			try {
				stop();
			}
			finally {
				depois.run();
			}
		});
	}

	@Override
	public void stop() {
		rodando = false;
		long limite = System.nanoTime() + PrazosDoDesligamento.PRAZO_HTTP_E_WEBHOOK.minus(FOLGA).toNanos();
		fila.fechar();
		try {
			// A fila vazia quer dizer que todo evento já entregou o seu resto ao executor; só então ele para de aceitar tarefa
			while (fila.quantas() > 0 && System.nanoTime() < limite) {
				Thread.sleep(20);
			}
			executor.shutdown();
			if (executor.awaitTermination(Math.max(limite - System.nanoTime(), 0), TimeUnit.NANOSECONDS)) {
				return;
			}
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
		int interrompidas = threads.emCurso();
		executor.shutdownNow();
		log.warn("Desligamento: {} tarefa(s) do webhook interrompida(s) depois de {} s", interrompidas,
				PrazosDoDesligamento.PRAZO_HTTP_E_WEBHOOK.toSeconds());
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		return WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE;
	}
}
