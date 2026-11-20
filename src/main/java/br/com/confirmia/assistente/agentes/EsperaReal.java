package br.com.confirmia.assistente.agentes;

import java.time.Duration;

import org.springframework.stereotype.Component;

/** A {@link Espera} de produção: dorme de verdade (o {@code time.sleep} do SDK). Interrompida, devolve o sinal e segue. */
@Component
class EsperaReal implements Espera {

	@Override
	public void dormir(Duration duracao) {
		try {
			Thread.sleep(duracao);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
	}
}
