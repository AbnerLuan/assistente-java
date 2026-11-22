package br.com.confirmia.assistente.atendimento;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A {@link EsperaDaNovaTentativa} dos testes da 13a (D5): registra a duração pedida e NÃO dorme. Com {@link #dormirDeVerdade} ligado,
 * dorme o que foi pedido (só o teste "o prazo estoura durante a espera da nova tentativa" liga isso). A interrupção da thread
 * aborta a espera, como a do cancelamento (CA13.5).
 */
public final class EsperaDaNovaTentativaDeTeste implements EsperaDaNovaTentativa {

	private final List<Duration> pedidas = new CopyOnWriteArrayList<>();
	public volatile boolean dormirDeVerdade;
	/** Roda quando a espera é pedida (antes de "dormir"): o teste "recusa e depois aceita" sobe a empresa aqui. */
	public volatile Runnable aoEsperar;

	@Override
	public void esperar(Duration duracao) throws InterruptedException {
		pedidas.add(duracao);
		Runnable acao = aoEsperar;
		if (acao != null) {
			acao.run();
		}
		if (dormirDeVerdade) {
			Thread.sleep(duracao);
		}
	}

	public List<Duration> pedidas() {
		return new ArrayList<>(pedidas);
	}

	public void zerar() {
		pedidas.clear();
		dormirDeVerdade = false;
		aoEsperar = null;
	}
}
