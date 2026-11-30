package br.com.confirmia.assistente.base.ia;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * "A IA responde agora neste número?" para cada número do cliente do contexto (spec U5 lote 2, U4). O painel do cliente lê por aqui,
 * sem depender do módulo do atendimento, que implementa (regra única em {@code RespostaDaIa}).
 */
public interface RespostaDaIaPorNumero {

	/** Um número ativo e a resposta da IA nele; {@code conexao} é a mesma de {@code /api/numeros}. {@code fatosDuradouros}: conectado, modo com IA, serviços e provedor (sem horário nem limite). */
	record DoNumero(long numeroId, @Nullable String apelido, boolean principal, String conexao, boolean comServicos, boolean responde,
			boolean fatosDuradouros, String motivo, String frase) {
	}

	/** Os números ativos do cliente do contexto, por id, mais o principal mesmo inativo (o passo dele é dele, não do secundário). */
	List<DoNumero> doClienteAtual();
}
