package br.com.confirmia.assistente.agentes;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import br.com.confirmia.assistente.ia.ClienteAnthropic;
import br.com.confirmia.assistente.ia.Espera;

/**
 * A {@link Espera} de teste (D2): registra a espera pedida pela política de retentativa do ClienteAnthropic e volta na hora:
 * os testes não dormem.
 */
public class EsperaDeTeste implements Espera {

	private final List<Duration> esperas = new CopyOnWriteArrayList<>();

	@Override
	public void dormir(Duration duracao) {
		esperas.add(duracao);
	}

	public List<Duration> esperas() {
		return List.copyOf(esperas);
	}

	public void zerar() {
		esperas.clear();
	}
}
