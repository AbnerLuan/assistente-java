package br.com.confirmia.assistente.agenda;

import org.jspecify.annotations.Nullable;

/** O que a IA precisa saber da agenda a que o número aponta, quando o portão vale para ele (DG4.2). */
public record AgendaDoNumero(long agendaId, String fuso, String modoIa, int iaAlteraAteHoras, int ofertas, @Nullable Integer sugerirAposFaltas,
		int pendenteValidadeMin,
		boolean listaDeEspera) {
}
