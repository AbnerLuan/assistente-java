package br.com.confirmia.assistente.agenda;

/** Um serviço com a contagem de compromissos futuros (pendente, marcado ou confirmado) que o usam. */
public record ServicoComUso(Servico servico, long compromissosFuturos) {
}
