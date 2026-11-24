package br.com.confirmia.assistente.atendimento.envios;

import java.time.Duration;
import java.util.concurrent.locks.LockSupport;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** A pausa de produção: estaciona a thread contra o {@link Monotonico} e volta cedo (com a flag de interrupção) se interrompida. */
@Component
@NoPerfilAtendimento
class PausaMonotonica implements PausaDoTrabalhador {

	private final Monotonico monotonico;

	PausaMonotonica(Monotonico monotonico) {
		this.monotonico = monotonico;
	}

	@Override
	public void esperar(Duration duracao) {
		long inicio = monotonico.nanos();
		long total = duracao.toNanos();
		long resta;
		while ((resta = total - (monotonico.nanos() - inicio)) > 0) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}
			LockSupport.parkNanos(Math.min(resta, 50_000_000L));
		}
	}
}
