package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;

/**
 * Um horário ofertado a uma entrada da lista de espera (AG6, DG6.1): o compromisso {@code pendente} que o segura no banco, o início e até quando a oferta vale ({@code ate}: a entrada volta a
 * {@code ativa} se vencer).
 */
public record Oferta(long esperaId, long compromissoId, long agendaId, long conversaId, long servicoId, Instant inicio, Instant ate,
		List<RecursoEscolhido> recursos) {
}
