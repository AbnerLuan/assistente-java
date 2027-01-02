package br.com.confirmia.assistente.base.concorrencia;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * A trava de envio por destinatário (locks.py:59-109, spec 08 D9). Comum a todos os números (chave = jid do destino): um
 * envio de outro número só é registrado em mensagem_enviada quando o sendText dele volta, e a mensagem pode chegar antes
 * disso. Quem envia segura a trava desde antes do POST até depois do registro; quem confere a origem antes de enviar pega a
 * mesma trava, então espera o registro. Ordem fixa: lock da conversa e só depois a trava de envio, nunca o contrário. Justa e
 * não reentrante; a entrada sai do mapa quando ninguém segura nem espera.
 */
@Component
public class TravasDeEnvio {

	/** O envio com o POST ainda em andamento. */
	public record EnvioEmCurso(String jid, long numeroId, String texto) {
	}

	private static final class Vaga {

		final Semaphore semaforo = new Semaphore(1, true);
		// Protegidos pelo monitor do mapa
		int usuarios;
		EnvioEmCurso emCurso;
	}

	private static final Logger log = LoggerFactory.getLogger(TravasDeEnvio.class);

	private final Map<String, Vaga> vagas = new HashMap<>();
	private final List<BiConsumer<Long, String>> antesDeCadaEnvio = new CopyOnWriteArrayList<>();

	/** Registra quem precisa saber de todo envio (número, jid de destino), já com a trava e antes do POST. */
	public void antesDeCadaEnvio(BiConsumer<Long, String> observador) {
		antesDeCadaEnvio.add(observador);
	}

	/** Uma falha de quem observa não segura a mensagem; vai só o tipo dela ao log. */
	private void avisar(long numeroId, String jid) {
		for (var observador : antesDeCadaEnvio) {
			try {
				observador.accept(numeroId, jid);
			}
			catch (RuntimeException falha) {
				log.error("Envio: falha ao avisar antes do envio do número {} ({})", numeroId, falha.getClass().getSimpleName());
			}
		}
	}

	public <T> T comTrava(String jid, long numeroId, String texto, Supplier<T> acao) {
		Vaga vaga;
		synchronized (vagas) {
			vaga = vagas.computeIfAbsent(jid, k -> new Vaga());
			vaga.usuarios++;
		}
		boolean segurando = false;
		try {
			try {
				vaga.semaforo.acquire();
				segurando = true;
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
				throw new CancellationException("espera pela trava de envio interrompida");
			}
			synchronized (vagas) {
				vaga.emCurso = new EnvioEmCurso(jid, numeroId, texto);
			}
			try {
				avisar(numeroId, jid);
				return acao.get();
			}
			finally {
				synchronized (vagas) {
					vaga.emCurso = null;
				}
			}
		}
		finally {
			if (segurando) {
				vaga.semaforo.release();
			}
			synchronized (vagas) {
				if (--vaga.usuarios == 0 && vagas.get(jid) == vaga) {
					vagas.remove(jid);
				}
			}
		}
	}

	/** Cada envio com o POST ainda em andamento. */
	public List<EnvioEmCurso> emCurso() {
		synchronized (vagas) {
			var lista = new ArrayList<EnvioEmCurso>();
			vagas.values().forEach(v -> {
				if (v.emCurso != null) {
					lista.add(v.emCurso);
				}
			});
			return lista;
		}
	}

	public int quantas() {
		synchronized (vagas) {
			return vagas.size();
		}
	}
}
