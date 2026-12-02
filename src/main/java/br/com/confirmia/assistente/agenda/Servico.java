package br.com.confirmia.assistente.agenda;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Um serviço da agenda. A pausa é opcional (os dois campos ou nenhum): o profissional fica livre entre {@code pausaInicioMin} e {@code pausaInicioMin + pausaMin}.
 * {@code recursoIds} são os recursos que o serviço exige (um de cada tipo listado); vazio = um profissional ativo qualquer (DA9).
 */
public record Servico(@Nullable Long id, long agendaId, String nome, int duracaoMin, @Nullable Integer pausaInicioMin, @Nullable Integer pausaMin,
		int intervaloDepoisMin,
		boolean iaPodeMarcar, String notaParaIa, boolean ativo, List<Long> recursoIds) {
}
