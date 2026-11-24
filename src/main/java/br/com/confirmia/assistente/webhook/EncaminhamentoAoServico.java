package br.com.confirmia.assistente.webhook;

import br.com.confirmia.assistente.canal.ContextoDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/** Destino SERVICO: entrega a mensagem ao serviço externo da conversa (implementada em {@code servicos/EncaminhamentoHttp}). */
public interface EncaminhamentoAoServico {

	void encaminhar(ContextoDaMensagem contexto, Entrada entrada);
}
