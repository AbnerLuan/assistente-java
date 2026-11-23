package br.com.confirmia.assistente.atendimento.envios;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A pausa de CICLO_S entre dois ciclos do {@code rodar()} (spec 16, D5), sem dormir: registra a duracao pedida e conta as voltas. Depois
 * de {@code paraDepoisDe} voltas, interrompe a thread que chamou ({@code Thread.currentThread().interrupt()}): e assim que o teste faz o
 * {@code rodar()} voltar (o laco de producao termina quando a thread e interrompida).
 */
public class PausaDeTeste implements PausaDoTrabalhador {

	public volatile int paraDepoisDe = Integer.MAX_VALUE;
	/** Executado a cada pausa (antes de contar a parada): o teste conserta/quebra algo entre dois ciclos. */
	public volatile Runnable aoEsperar;
	public final AtomicInteger voltas = new AtomicInteger();
	public final List<Duration> pedidas = new CopyOnWriteArrayList<>();

	public void reiniciar() {
		paraDepoisDe = Integer.MAX_VALUE;
		aoEsperar = null;
		voltas.set(0);
		pedidas.clear();
	}

	@Override
	public void esperar(Duration duracao) {
		pedidas.add(duracao);
		Runnable gancho = aoEsperar;
		if (gancho != null) {
			gancho.run();
		}
		if (voltas.incrementAndGet() >= paraDepoisDe) {
			Thread.currentThread().interrupt();
		}
	}
}
