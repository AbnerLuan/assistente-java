package br.com.confirmia.assistente.base.concorrencia;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

/**
 * Lock por conversa, chave (numero_id, jid), como o locks.py (spec 03, D3). Justo (ordem de chegada), não reentrante
 * (quem já segura não pode pedir de novo: a vaga é de um pedido, não da thread) e sem vazamento: a entrada sai do
 * mapa quando ninguém segura nem espera. Com espera máxima, desiste no prazo sem deixar a vaga presa. Serve também a
 * um jid que ainda não tem conversa.
 *
 * <p>
 * Spec 08 (D5, D7): o pedido do lock se divide em {@link #reservar} (entra na fila, na hora) e
 * {@link Reserva#executar} (espera a vez e roda). Assim quem decide a ordem de chegada (a fila da conversa do webhook, os
 * lembretes) reserva a vaga na ordem certa e deixa a espera para outra thread. A vaga também sabe qual thread a segura,
 * para o canal conferir que todo envio acontece sob o lock ({@link #seguradoPelaThreadAtual}).
 */
@Component
public class LocksDeConversa {

	private record Chave(long numeroId, String jid) {
	}

	private static final class Vaga {

		// Quem espera, na ordem de chegada; protegidos pelo monitor do mapa, como o resto
		final ArrayDeque<Reserva> espera = new ArrayDeque<>();
		Reserva dono;
		// Quem segura mais quem espera
		int usuarios;
	}

	/** Um lugar na fila de uma conversa. Pedido uma vez, executado uma vez (ou cancelado). */
	public final class Reserva {

		private final Chave chave;
		private final Vaga vaga;
		private final CountDownLatch vez = new CountDownLatch(1);
		// Protegidos pelo monitor do mapa
		private boolean encerrada;
		private Thread thread;

		private Reserva(Chave chave, Vaga vaga) {
			this.chave = chave;
			this.vaga = vaga;
		}

		public <T> T executar(Supplier<T> acao) {
			return executar(null, acao);
		}

		/** Espera a vez (no máximo {@code espera}, se dada) e roda a ação com a vaga; solta a vaga no fim, com ou sem erro. */
		public <T> T executar(Duration espera, Supplier<T> acao) {
			boolean veio;
			try {
				if (espera == null) {
					vez.await();
					veio = true;
				}
				else {
					veio = vez.await(Math.max(espera.toNanos(), 0), TimeUnit.NANOSECONDS);
				}
			}
			catch (InterruptedException interrompida) {
				// Sai da fila sem a vaga (ou devolve a que já tinha chegado): nada fica preso
				encerrar();
				Thread.currentThread().interrupt();
				throw new CancellationException("espera pelo lock da conversa interrompida");
			}
			if (!veio) {
				encerrar();
				throw new ConversaOcupada("conversa ocupada por mais de " + espera.toMillis() + " ms");
			}
			synchronized (vagas) {
				thread = Thread.currentThread();
			}
			try {
				return acao.get();
			}
			finally {
				encerrar();
			}
		}

		/** Desiste do lugar (ou o devolve), se ainda não foi executado. Pode ser chamado de qualquer thread e mais de uma vez. */
		public void cancelar() {
			encerrar();
		}

		private void encerrar() {
			synchronized (vagas) {
				if (encerrada) {
					return;
				}
				encerrada = true;
				if (vaga.dono == this) {
					vaga.dono = vaga.espera.poll();
					if (vaga.dono != null) {
						vaga.dono.vez.countDown();
					}
				}
				else {
					vaga.espera.remove(this);
				}
				if (--vaga.usuarios == 0 && vagas.get(chave) == vaga) {
					vagas.remove(chave);
				}
			}
		}
	}

	private final Map<Chave, Vaga> vagas = new HashMap<>();

	/** Entra na fila da conversa agora. Quem reserva precisa executar ou cancelar: senão a vaga fica presa. */
	public Reserva reservar(long numeroId, String jid) {
		Chave chave = new Chave(numeroId, jid);
		synchronized (vagas) {
			Vaga vaga = vagas.computeIfAbsent(chave, k -> new Vaga());
			vaga.usuarios++;
			var reserva = new Reserva(chave, vaga);
			if (vaga.dono == null) {
				vaga.dono = reserva;
				reserva.vez.countDown();
			}
			else {
				vaga.espera.add(reserva);
			}
			return reserva;
		}
	}

	public <T> T comLock(long numeroId, String jid, Supplier<T> acao) {
		return reservar(numeroId, jid).executar(acao);
	}

	/** Com espera máxima: lança ConversaOcupada no prazo, sem deixar a vaga presa. */
	public <T> T comLock(long numeroId, String jid, Duration espera, Supplier<T> acao) {
		return reservar(numeroId, jid).executar(espera, acao);
	}

	public boolean ocupado(long numeroId, String jid) {
		synchronized (vagas) {
			Vaga vaga = vagas.get(new Chave(numeroId, jid));
			return vaga != null && vaga.dono != null;
		}
	}

	/** A thread de quem chama segura (já está executando com) a vaga desta conversa? */
	public boolean seguradoPelaThreadAtual(long numeroId, String jid) {
		synchronized (vagas) {
			Vaga vaga = vagas.get(new Chave(numeroId, jid));
			return vaga != null && vaga.dono != null && vaga.dono.thread == Thread.currentThread();
		}
	}

	/** Entradas no mapa (para testes e diagnóstico). */
	public int quantos() {
		synchronized (vagas) {
			return vagas.size();
		}
	}
}
