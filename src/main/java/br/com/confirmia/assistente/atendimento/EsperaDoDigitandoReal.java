package br.com.confirmia.assistente.atendimento;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** O {@code asyncio.sleep}: dorme; interrompida (desligamento), vira o cancelamento da tarefa. */
@Component
@NoPerfilAtendimento
public class EsperaDoDigitandoReal implements EsperaDoDigitando {

	@Override
	public void dormir(Duration duracao) {
		try {
			Thread.sleep(duracao);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
			throw new CancellationException("espera do digitando interrompida");
		}
	}
}
