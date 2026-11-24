package br.com.confirmia.assistente.webhook;

/** Recebe a mensagem no ATENDIMENTO, depois do dedupe e do jid. Implementação: {@code atendimento/ProcessadorDoModulo}. */
public interface ProcessadorDoAtendimento {

	void processar(MensagemRecebida m);
}
