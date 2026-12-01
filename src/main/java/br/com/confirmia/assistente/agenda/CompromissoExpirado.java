package br.com.confirmia.assistente.agenda;

/** Evento de domínio: um pendente venceu e virou cancelado (DA12). O aviso à equipe e a mensagem ao contato são da AG4. */
public record CompromissoExpirado(long compromissoId, long agendaId) {
}
