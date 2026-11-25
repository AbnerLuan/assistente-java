package br.com.confirmia.assistente.base.teste;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;

/**
 * Roda a chamada numa thread nova, sem o cliente que o {@link ClienteDoTeste} liga em volta do teste (spec F2b): na produção o pedido HTTP chega a
 * uma thread sem cliente nenhum e é o filtro que o liga, a partir do token; no teste, o {@code ScopedValue} do teste valeria para o filtro também
 * (e um cliente diferente do token daria {@code IllegalStateException}). O {@code ScopedValue} não passa para a thread nova, como na produção.
 */
public final class ForaDoContexto {

	private ForaDoContexto() {
	}

	public static <T> T chamar(Callable<T> chamada) {
		try (var executor = Executors.newSingleThreadExecutor()) {
			return executor.submit(chamada).get();
		}
		catch (ExecutionException erro) {
			Throwable causa = erro.getCause();
			if (causa instanceof RuntimeException r) {
				throw r;
			}
			if (causa instanceof Error e) {
				throw e;
			}
			throw new IllegalStateException(causa);
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(erro);
		}
	}

	public static void executar(Runnable chamada) {
		chamar(() -> {
			chamada.run();
			return null;
		});
	}
}
