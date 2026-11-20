package br.com.confirmia.assistente.webhook;

/** Destino SERVICO (roteamento.encaminhar_para_servico): a spec 10 preenche; o padrão só registra em DEBUG. */
public interface EncaminhamentoAoServico {

	void encaminhar(ContextoDaMensagem contexto, Entrada entrada);
}
