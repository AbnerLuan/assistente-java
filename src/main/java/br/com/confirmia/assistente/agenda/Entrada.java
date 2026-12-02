package br.com.confirmia.assistente.agenda;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * Uma entrada da lista de espera (AG6). {@code preferencia} é o que a pessoa pediu em português ("às quintas, à tarde", vazio se qualquer horário); {@code ofertadoInicio} e {@code ofertadoAte}
 * valem enquanto a entrada está {@code ofertada}; {@code compromissoId} é o pendente que segura o horário da oferta.
 */
public record Entrada(long id, long agendaId, long conversaId, String contatoNome, long servicoId, String servicoNome, @Nullable Long recursoId,
		@Nullable String recursoNome, Set<DayOfWeek> dias, Set<Periodo> periodos, String preferencia, LocalDate validoAte, SituacaoDaEspera situacao,
		@Nullable Instant ofertadoInicio, @Nullable Instant ofertadoAte, @Nullable Long compromissoId, Origem origem, Instant criadoEm) {
}
