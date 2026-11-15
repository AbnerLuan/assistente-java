package br.com.confirmia.assistente.webhook;

/** Recebe a mensagem no ATENDIMENTO, depois do dedupe e do jid (spec 03). O módulo fica para depois. */
public interface ProcessadorDoAtendimento {

	void processar(MensagemRecebida m);
}
