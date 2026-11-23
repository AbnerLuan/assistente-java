package br.com.confirmia.assistente.atendimento.envios;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Porte da classe {@code Aleatorio} dos testes do Python (spec 16, D5): {@code randint(0, x)} devolve {@code zero}; os outros
 * ({@code randint(min, max)}) devolvem {@code intervalo} (null = o minimo). Guarda as chamadas, em ordem: a ordem do Python e uma em
 * {@code criar}, uma em cada agendamento aleatorio, uma em cada adiamento por janela ou teto e uma em {@code retomar}.
 */
public class SorteioDeTeste implements Sorteio {

	public record Chamada(int a, int b) {
	}

	public volatile Integer intervalo;
	public volatile int zero;
	/** Quando nao nulo, decide o sorteio (so as chamadas continuam registradas): o teste com o SorteioSeguro real. */
	public volatile Sorteio delegado;
	public final List<Chamada> chamadas = new CopyOnWriteArrayList<>();

	public void reiniciar() {
		intervalo = null;
		zero = 0;
		delegado = null;
		chamadas.clear();
	}

	@Override
	public int randint(int a, int b) {
		chamadas.add(new Chamada(a, b));
		if (delegado != null) {
			return delegado.randint(a, b);
		}
		if (a == 0) {
			return zero;
		}
		return intervalo == null ? a : intervalo;
	}

	public Chamada ultima() {
		return chamadas.getLast();
	}
}
