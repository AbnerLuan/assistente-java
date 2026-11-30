package br.com.confirmia.assistente.base.ia;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * "A IA responde agora neste número?" para cada número do cliente do contexto (spec U5 lote 2, U4). O painel do cliente lê por aqui,
 * sem depender do módulo do atendimento, que implementa (regra única em {@code RespostaDaIa}).
 */
public interface RespostaDaIaPorNumero {

	/** Um número ativo e a resposta da IA nele; {@code conexao} é a mesma de {@code /api/numeros}. */
	record DoNumero(long numeroId, @Nullable String apelido, boolean principal, String conexao, boolean comServicos, boolean responde,
			String motivo, String frase) {
	}

	/** Os números ativos do cliente do contexto, por id. */
	List<DoNumero> doClienteAtual();
}
