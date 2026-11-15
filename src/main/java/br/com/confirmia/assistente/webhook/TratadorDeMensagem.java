package br.com.confirmia.assistente.webhook;

/** Trata a mensagem no PESSOAL, chamado dentro do lock da conversa (spec 03). Agente e serviço ficam para depois. */
public interface TratadorDeMensagem {

	void tratar(MensagemRecebida m);
}
