package br.com.confirmia.assistente.base.teste;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * O teste que cria a própria thread ou executor entrega o cliente a ela, como a produção faz com {@code ContextoDoCliente.propagar} (spec F2a, D3).
 * Dois nomes porque a lambda de uma expressão serve aos dois tipos e o Java escolheria o {@code Callable}.
 */
public final class Propaga {

	private Propaga() {
	}

	public static Runnable run(Runnable trabalho) {
		return ContextoDoCliente.propagar(trabalho);
	}

	public static <T> Callable<T> call(Callable<T> trabalho) {
		return ContextoDoCliente.propagar(trabalho);
	}

	public static <T> Supplier<T> supply(Supplier<T> trabalho) {
		Callable<T> propagado = ContextoDoCliente.propagar(trabalho::get);
		return () -> {
			try {
				return propagado.call();
			}
			catch (RuntimeException erro) {
				throw erro;
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		};
	}
}
