package br.com.confirmia.assistente.agentes;

import br.com.confirmia.assistente.base.whatsapp.ContextoDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/**
 * Onde o Python chamaria o {@code conversar} (agentes.responder do carimbo em diante): a spec 10 preenche. O padrão só
 * registra em DEBUG e não envia nada. {@code imagem} traz os bytes quando a entrada é uma imagem.
 */
public interface CerebroDoAgente {

	void continuar(ContextoDaMensagem contexto, Entrada entrada, byte[] imagem);
}
