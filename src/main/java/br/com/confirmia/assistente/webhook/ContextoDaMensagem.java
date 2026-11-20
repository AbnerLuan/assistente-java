package br.com.confirmia.assistente.webhook;

import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.NumeroDoCanal;

/**
 * O que o destino recebe junto com a entrada (roteamento.Contexto). {@code canal} é o {@link CanalDaMensagem}: todo envio
 * daqui confere antes a origem da mensagem.
 */
public record ContextoDaMensagem(ConversaDaMensagem conversa, NumeroDoCanal numero, CanalDoNumero canal) {
}
