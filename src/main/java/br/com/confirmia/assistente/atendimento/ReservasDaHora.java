package br.com.confirmia.assistente.atendimento;

import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * As mensagens da IA reservadas para envio, por número (agendador.py:75-77 e {@code _Reserva}, :362-384): o POST em curso ainda não
 * está em {@code mensagem}, então a reserva soma à contagem do limite por hora e conversas em paralelo não passam dele juntas.
 * Reservada quando a conferência da 1ª mensagem passa, realizada uma a uma quando gravada, e o resto solto no fim (descarte, erro ou
 * cancelamento).
 */
@Component
@NoPerfilAtendimento
public class ReservasDaHora {

	private final Map<Long, Integer> reservadas = new HashMap<>();

	/** As mensagens de um pedido no limite por hora. */
	public final class Reserva {

		private final long numeroId;
		private int n;

		private Reserva(long numeroId) {
			this.numeroId = numeroId;
		}

		/** Quantas mensagens ainda reservadas por esta reserva. */
		public int n() {
			synchronized (reservadas) {
				return n;
			}
		}

		public void fazer(int quantas) {
			synchronized (reservadas) {
				n += quantas;
				reservadas.merge(numeroId, quantas, Integer::sum);
			}
		}

		/** soltar(null) solta tudo; soltar(k) solta no máximo k, nunca mais que n. */
		public void soltar(Integer quantas) {
			synchronized (reservadas) {
				int solta = quantas == null ? n : Math.min(quantas, n);
				if (solta == 0) {
					return;
				}
				n -= solta;
				int restante = reservadas.getOrDefault(numeroId, 0) - solta;
				if (restante > 0) {
					reservadas.put(numeroId, restante);
				}
				else {
					reservadas.remove(numeroId);
				}
			}
		}
	}

	public Reserva reserva(long numeroId) {
		return new Reserva(numeroId);
	}

	/** O {@code _reservadas.get(numero_id, 0)}. */
	public int reservadas(long numeroId) {
		synchronized (reservadas) {
			return reservadas.getOrDefault(numeroId, 0);
		}
	}

	public void zerar() {
		synchronized (reservadas) {
			reservadas.clear();
		}
	}
}
