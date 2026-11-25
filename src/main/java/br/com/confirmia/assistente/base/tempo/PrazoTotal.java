package br.com.confirmia.assistente.base.tempo;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * O {@code asyncio.wait_for} do Python: roda a tarefa com um prazo TOTAL (e não por leitura). Ao estourar, chama
 * {@code aoEstourar} (para abortar a conexão) e levanta {@link TimeoutException}. Qualquer outra falha da tarefa sobe como ela é.
 */
public final class PrazoTotal {

	private static final ExecutorService EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

	private PrazoTotal() {
	}

	public static <T> T executar(Duration prazo, Callable<T> tarefa, Runnable aoEstourar) throws Exception {
		// A tarefa pode tocar no banco (a assistente, as ferramentas): roda no cliente de quem a pediu (spec F2, D3)
		var futuro = EXECUTOR.submit(ContextoDoCliente.propagar(tarefa));
		try {
			return futuro.get(prazo.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException estourou) {
			aoEstourar.run();
			futuro.cancel(true);
			throw estourou;
		}
		catch (InterruptedException interrompida) {
			aoEstourar.run();
			futuro.cancel(true);
			throw interrompida;
		}
		catch (ExecutionException falha) {
			if (falha.getCause() instanceof Exception e) {
				throw e;
			}
			throw falha;
		}
	}
}
