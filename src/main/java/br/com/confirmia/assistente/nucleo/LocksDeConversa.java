package br.com.confirmia.assistente.nucleo;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

/**
 * Lock por conversa, chave (numero_id, jid), como o locks.py (spec 03, D3). Justo (ordem de chegada), não reentrante
 * (quem já segura não pode pedir de novo: a vaga é de um pedido, não da thread) e sem vazamento: a entrada sai do
 * mapa quando ninguém segura nem espera. Com espera máxima, desiste no prazo sem deixar a vaga presa. Serve também a
 * um jid que ainda não tem conversa.
 */
@Component
public class LocksDeConversa {

	private record Chave(long numeroId, String jid) {
	}

	private static final class Vaga {

		// Justo: o tryAcquire com prazo respeita a fila (o sem prazo, "tryAcquire()", furaria)
		final Semaphore semaforo = new Semaphore(1, true);
		// Quem segura mais quem espera; protegido pelo monitor do mapa
		int usuarios;
	}

	private final Map<Chave, Vaga> vagas = new HashMap<>();

	public <T> T comLock(long numeroId, String jid, Supplier<T> acao) {
		return executar(numeroId, jid, null, acao);
	}

	/** Com espera máxima: lança ConversaOcupada no prazo, sem deixar a vaga presa. */
	public <T> T comLock(long numeroId, String jid, Duration espera, Supplier<T> acao) {
		return executar(numeroId, jid, espera, acao);
	}

	public boolean ocupado(long numeroId, String jid) {
		synchronized (vagas) {
			Vaga vaga = vagas.get(new Chave(numeroId, jid));
			return vaga != null && vaga.semaforo.availablePermits() == 0;
		}
	}

	/** Entradas no mapa (para testes e diagnóstico). */
	public int quantos() {
		synchronized (vagas) {
			return vagas.size();
		}
	}

	private <T> T executar(long numeroId, String jid, Duration espera, Supplier<T> acao) {
		Chave chave = new Chave(numeroId, jid);
		Vaga vaga = entrar(chave);
		boolean segurando = false;
		try {
			segurando = pegar(vaga, espera);
			if (!segurando) {
				throw new ConversaOcupada("conversa ocupada por mais de " + espera.toMillis() + " ms");
			}
			return acao.get();
		}
		finally {
			if (segurando) {
				vaga.semaforo.release();
			}
			sair(chave, vaga);
		}
	}

	private static boolean pegar(Vaga vaga, Duration espera) {
		try {
			if (espera == null) {
				vaga.semaforo.acquire();
				return true;
			}
			return vaga.semaforo.tryAcquire(Math.max(espera.toNanos(), 0), TimeUnit.NANOSECONDS);
		}
		catch (InterruptedException interrompida) {
			// Sai da fila sem a vaga: o finally só devolve a quem a pegou
			Thread.currentThread().interrupt();
			throw new CancellationException("espera pelo lock da conversa interrompida");
		}
	}

	private Vaga entrar(Chave chave) {
		synchronized (vagas) {
			Vaga vaga = vagas.computeIfAbsent(chave, k -> new Vaga());
			vaga.usuarios++;
			return vaga;
		}
	}

	private void sair(Chave chave, Vaga vaga) {
		synchronized (vagas) {
			if (--vaga.usuarios == 0 && vagas.get(chave) == vaga) {
				vagas.remove(chave);
			}
		}
	}
}
