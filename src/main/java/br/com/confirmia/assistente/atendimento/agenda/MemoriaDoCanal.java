package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * As últimas trocas de cada canal do agente (spec AGD, DAGD.7): só em memória, no máximo {@value #MAXIMO} e de até 30 minutos; somem no reinício. Nunca vão a banco nem a log.
 */
@Component
@NoPerfilAtendimento
class MemoriaDoCanal {

	static final int MAXIMO = 6;
	static final Duration VALIDADE = Duration.ofMinutes(30);

	record Troca(Instant em, String pedido, String resposta) {

		@Override
		public String toString() {
			return "Troca[" + em + "]";
		}
	}

	private record Canal(long cliente, long numeroId, String jid) {
	}

	private final Map<Canal, ArrayDeque<Troca>> canais = new ConcurrentHashMap<>();
	private final Clock relogio;

	MemoriaDoCanal(Clock relogio) {
		this.relogio = relogio;
	}

	private static Canal canal(long numeroId, String jid) {
		return new Canal(ContextoDoCliente.exigir().valor(), numeroId, jid);
	}

	/** Tira o que venceu, de todos os canais. */
	private void limpar() {
		Instant corte = relogio.instant().minus(VALIDADE);
		canais.keySet().forEach(k -> canais.computeIfPresent(k, (chave, fila) -> {
			fila.removeIf(t -> t.em().isBefore(corte));
			return fila.isEmpty() ? null : fila;
		}));
	}

	List<Troca> recentes(long numeroId, String jid) {
		limpar();
		var saida = new java.util.ArrayList<Troca>();
		canais.computeIfPresent(canal(numeroId, jid), (k, fila) -> {
			saida.addAll(fila);
			return fila;
		});
		return saida;
	}

	void lembrar(long numeroId, String jid, String pedido, String resposta) {
		canais.compute(canal(numeroId, jid), (k, fila) -> {
			var f = fila == null ? new ArrayDeque<Troca>() : fila;
			f.addLast(new Troca(relogio.instant(), pedido, resposta));
			while (f.size() > MAXIMO) {
				f.removeFirst();
			}
			return f;
		});
	}
}
