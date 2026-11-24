package br.com.confirmia.assistente.base.whatsapp;

import br.com.confirmia.assistente.base.whatsapp.CanalDoNumero;
import br.com.confirmia.assistente.base.whatsapp.NumeroDoCanal;

/**
 * O que o destino recebe junto com a entrada (roteamento.Contexto). {@code canal} é o {@link CanalDaMensagem}: todo envio
 * daqui confere antes a origem da mensagem.
 */
public record ContextoDaMensagem(ConversaDaMensagem conversa, NumeroDoCanal numero, CanalDoNumero canal) {
}
