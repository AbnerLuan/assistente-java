package br.com.confirmia.assistente.agenda;

/** Um recurso com a contagem de compromissos futuros (pendente, marcado ou confirmado) que o ocupam. */
public record RecursoComUso(Recurso recurso, long compromissosFuturos) {
}
