package br.com.confirmia.assistente.webhook;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * Onde o processamento do webhook roda depois da resposta (spec 03, D3): uma thread virtual por evento, para
 * esperar o lock da conversa e o banco sem ocupar thread de plataforma. Quem desliga é a {@link DrenagemDoWebhook}, que espera as
 * respostas em curso antes de interromper o que sobrar (spec 18b, D9).
 */
@Configuration
class ExecutorDoWebhook {

	/** As threads virtuais do webhook, com a conta das que ainda não terminaram (a drenagem avisa quantas interrompeu). */
	static final class ThreadsDoWebhook implements ThreadFactory {

		private final ThreadFactory base = Thread.ofVirtual().name("webhook-", 0).factory();
		private final Set<Thread> vivas = ConcurrentHashMap.newKeySet();

		@Override
		public Thread newThread(Runnable tarefa) {
			Thread[] thread = new Thread[1];
			// O executor cria a thread na thread de quem entrega: o cliente dele vai junto (spec F2, D3)
			Runnable noCliente = ContextoDoCliente.propagar(tarefa);
			thread[0] = base.newThread(() -> {
				try {
					noCliente.run();
				}
				finally {
					vivas.remove(thread[0]);
				}
			});
			vivas.add(thread[0]);
			return thread[0];
		}

		int emCurso() {
			return vivas.size();
		}
	}

	@Bean
	ThreadsDoWebhook fabricaDeThreadsDoWebhook() {
		return new ThreadsDoWebhook();
	}

	@Bean(destroyMethod = "")
	ExecutorService threadsDoWebhook(ThreadsDoWebhook fabrica) {
		return Executors.newThreadPerTaskExecutor(fabrica);
	}

	@Bean
	FilaDaConversa filaDaConversa(@org.springframework.beans.factory.annotation.Qualifier("threadsDoWebhook") ExecutorService threads) {
		return new FilaDaConversa(threads);
	}
}
