package br.com.confirmia.assistente.base.teste;

import java.time.Duration;

import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * O relogio.monotonico() do Python nos testes (D5 da spec 07): em nanossegundos, anda junto com
 * {@link RelogioDeTeste#avancar} e nunca volta (como o RelogioFixo de tests/conftest.py). Comeca num valor alto e
 * arbitrario, para nenhuma janela depender de "zero".
 */
public class MonotonicoDeTeste implements Monotonico {

	private volatile long nanos = 10_000L * 1_000_000_000L;

	@Override
	public synchronized long nanos() {
		return nanos;
	}

	public synchronized void avancar(Duration tempo) {
		if (tempo.isNegative()) {
			throw new IllegalArgumentException("o monotonico nunca volta");
		}
		nanos += tempo.toNanos();
	}
}
