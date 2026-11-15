package br.com.confirmia.assistente.numeros.evolution;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Instâncias cuja sessão foi encerrada por quem opera (logout manual): equivale ao
 * {@code _motivo_da_queda_por_instancia[instancia] = 401} do Python (D8), só em memória.
 */
@Component
public class SessoesEncerradas {

	private final Set<String> encerradas = ConcurrentHashMap.newKeySet();

	public void marcar(String instancia) {
		encerradas.add(instancia);
	}

	public void limpar(String instancia) {
		encerradas.remove(instancia);
	}

	public boolean encerrada(String instancia) {
		return encerradas.contains(instancia);
	}
}
