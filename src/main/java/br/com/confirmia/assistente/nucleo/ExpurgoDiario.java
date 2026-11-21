package br.com.confirmia.assistente.nucleo;

import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** STUB da spec 18b (D7): o expurgo diario do PESSOAL. Ainda nao implementado: nao roda sozinho e ciclo() falha. */
@Component
public class ExpurgoDiario implements SmartLifecycle {

	/** Um ciclo: dedupe do webhook, lembretes e revisoes da Central (so PESSOAL) e log_servidor, cada parte no seu try. */
	public void ciclo() {
		throw new UnsupportedOperationException("spec 18b: ciclo ainda nao implementado");
	}

	@Override
	public void start() {
	}

	@Override
	public void stop() {
	}

	@Override
	public boolean isRunning() {
		return false;
	}
}
