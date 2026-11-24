package br.com.confirmia.assistente.webhook;

import br.com.confirmia.assistente.base.whatsapp.ContextoDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;

/** Destino SERVICO (roteamento.encaminhar_para_servico): a spec 10 preenche; o padrão só registra em DEBUG. */
public interface EncaminhamentoAoServico {

	void encaminhar(ContextoDaMensagem contexto, Entrada entrada);
}
