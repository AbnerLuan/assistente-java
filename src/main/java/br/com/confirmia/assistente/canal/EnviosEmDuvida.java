package br.com.confirmia.assistente.canal;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * Envios "em dúvida" (canal.py:43-96): o sendText que deu timeout (ou outra falha depois de a conexão abrir) ou que voltou sem
 * key.id pode ter saído, e o eco dele chega como fromMe sem registro. Fica aqui, em memória, (numero_id, destino, texto) por
 * 600 s; o consumidor é o ATENDIMENTO (spec 12). Cada envio reconhece um eco só.
 */
@Component
public class EnviosEmDuvida {

	private static final long EM_DUVIDA_NANOS = Duration.ofSeconds(600).toNanos();

	private record Chave(long numeroId, String destino) {
	}

	private record Registro(long nanos, String texto) {
	}

	private final Monotonico monotonico;
	private final Map<Chave, List<Registro>> registros = new HashMap<>();

	EnviosEmDuvida(Monotonico monotonico) {
		this.monotonico = monotonico;
	}

	private static Chave chave(long numeroId, String jid) {
		String identidade = Jids.identidade(jid);
		return new Chave(numeroId, identidade != null ? identidade : jid);
	}

	private void limpar(long agora) {
		for (Iterator<Map.Entry<Chave, List<Registro>>> it = registros.entrySet().iterator(); it.hasNext();) {
			var lista = it.next().getValue();
			lista.removeIf(r -> agora - r.nanos() >= EM_DUVIDA_NANOS);
			if (lista.isEmpty()) {
				it.remove();
			}
		}
	}

	public synchronized void registrar(long numeroId, String jid, String texto) {
		long agora = monotonico.nanos();
		limpar(agora);
		registros.computeIfAbsent(chave(numeroId, jid), k -> new ArrayList<>()).add(new Registro(agora, texto));
	}

	/** O fromMe é o eco de um envio em dúvida (mesmo número, mesmo chat, mesmo texto, no prazo)? Consome o registro. */
	public synchronized boolean ecoEmDuvida(long numeroId, String jid, String texto) {
		if (texto == null || texto.isEmpty()) {
			return false;
		}
		limpar(monotonico.nanos());
		Chave chave = chave(numeroId, jid);
		List<Registro> lista = registros.get(chave);
		if (lista == null) {
			return false;
		}
		for (int i = 0; i < lista.size(); i++) {
			if (lista.get(i).texto().equals(texto)) {
				lista.remove(i);
				if (lista.isEmpty()) {
					registros.remove(chave);
				}
				return true;
			}
		}
		return false;
	}

	public synchronized int quantos() {
		limpar(monotonico.nanos());
		return registros.values().stream().mapToInt(List::size).sum();
	}
}
