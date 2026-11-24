package br.com.confirmia.assistente.agentes;

import br.com.confirmia.assistente.canal.ContextoDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/**
 * O cérebro do PESSOAL: continua a mensagem depois do carimbo (conversa, limite, Claude com ferramentas, envio e gravação). A
 * única implementação é {@code RespostaComLlm}. {@code imagem} traz os bytes quando a entrada é uma imagem.
 */
public interface CerebroDoAgente {

	void continuar(ContextoDaMensagem contexto, Entrada entrada, byte[] imagem);
}
