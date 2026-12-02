package br.com.confirmia.assistente.agenda;

import org.jspecify.annotations.Nullable;

/** Um recurso da agenda: profissional, sala ou equipamento. {@code expedienteJson} nulo = segue o expediente da agenda. */
public record Recurso(@Nullable Long id, long agendaId, Tipo tipo, String nome, @Nullable String expedienteJson, int ordem, boolean ativo) {

	/** O id de quem já foi gravado (lido do banco ou devolvido por quem gravou). */
	public long idGravado() {
		return java.util.Objects.requireNonNull(id);
	}
}
