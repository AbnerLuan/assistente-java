package br.com.confirmia.assistente.webhook;

/** Trata a mensagem no PESSOAL, chamado dentro do lock da conversa. Implementação: {@link TratadorDoPessoal}. */
public interface TratadorDeMensagem {

	void tratar(MensagemRecebida m);
}
