package br.com.confirmia.assistente.atendimento;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;

/**
 * A {@code atend.esperas} do Python (D7 da 12b): o "digitando" não dorme; registra a duração pedida e quantos locks de conversa
 * estavam ocupados naquele instante (o lock da conversa nunca é segurado durante a espera). {@link #aoDormir} deixa um teste
 * agir DURANTE a espera (o atendente escreve no meio do "digitando").
 */
public class EsperaDoDigitandoDeTeste implements EsperaDoDigitando {

	/** Uma espera registrada. */
	public record Espera(Duration duracao, int locksOcupados) {

		public double segundos() {
			return duracao.toNanos() / 1e9;
		}
	}

	private final List<Espera> esperas = new CopyOnWriteArrayList<>();
	private final LocksDeConversa locks;
	public volatile Runnable aoDormir;

	public EsperaDoDigitandoDeTeste(LocksDeConversa locks) {
		this.locks = locks;
	}

	@Override
	public void dormir(Duration duracao) {
		esperas.add(new Espera(duracao, locks.quantos()));
		var acao = aoDormir;
		if (acao != null) {
			acao.run();
		}
	}

	public List<Espera> esperas() {
		return List.copyOf(esperas);
	}

	public void zerar() {
		esperas.clear();
		aoDormir = null;
	}
}
