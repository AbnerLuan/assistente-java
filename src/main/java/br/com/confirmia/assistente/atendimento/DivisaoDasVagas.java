package br.com.confirmia.assistente.atendimento;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos.Vencida;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Divide as vagas do agendador entre os clientes com fila (spec F3a, D6). Cada cliente com fila ocupa no máximo {@code ⌈concorrência / clientes com
 * fila⌉} vagas, contando as que já ocupa; as vagas que sobram vão para quem ainda tem fila. Quem começa a divisão gira a cada volta, então com menos
 * vagas que clientes nenhum cliente espera mais de {@code ⌈clientes / concorrência⌉} voltas. Dentro do cliente vale a ordem de hoje (a da leitura). O
 * único estado é a rodada e o cliente de cada conversa em processo, em memória por instância.
 */
@Component
@NoPerfilAtendimento
class DivisaoDasVagas {

	/** A conversa escolhida e o cliente dela (já ocupada no {@link EstadoDoAgendador}). */
	record Escolha(IdDoCliente cliente, Vencida conversa) {
	}

	private final EstadoDoAgendador memoria;

	DivisaoDasVagas(EstadoDoAgendador memoria) {
		this.memoria = memoria;
	}

	List<Escolha> escolher(Map<IdDoCliente, List<Vencida>> porCliente, int livres, int concorrencia) {
		var clientes = new ArrayList<IdDoCliente>();
		var filas = new ArrayList<ArrayDeque<Vencida>>();
		porCliente.forEach((cliente, fila) -> {
			if (!fila.isEmpty()) {
				clientes.add(cliente);
				filas.add(new ArrayDeque<>(fila));
			}
		});
		var escolhidas = new ArrayList<Escolha>();
		int n = clientes.size();
		if (n == 0) {
			return escolhidas;
		}
		int cota = (concorrencia + n - 1) / n;
		int inicio = (int) (memoria.proximaRodada() % n);
		for (boolean limitado : new boolean[]{true, false}) {
			boolean avancou = true;
			while (avancou && escolhidas.size() < livres) {
				avancou = false;
				for (int k = 0; k < n && escolhidas.size() < livres; k++) {
					int i = (inicio + k) % n;
					if (limitado && memoria.ocupadasDe(clientes.get(i).valor()) >= cota) {
						continue;
					}
					avancou |= tentar(clientes.get(i), filas.get(i), escolhidas);
				}
			}
		}
		return escolhidas;
	}

	/** Ocupa a próxima conversa da fila do cliente que ainda não está em processo. */
	private boolean tentar(IdDoCliente cliente, ArrayDeque<Vencida> fila, List<Escolha> escolhidas) {
		while (!fila.isEmpty()) {
			Vencida linha = fila.poll();
			if (memoria.ocupar(linha.conversaId(), cliente.valor())) {
				escolhidas.add(new Escolha(cliente, linha));
				return true;
			}
		}
		return false;
	}
}
