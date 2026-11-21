package br.com.confirmia.assistente.atendimento;

import br.com.confirmia.assistente.webhook.MensagemRecebida;

/**
 * O encaixe da spec 13 (D5): a mensagem de um colaborador ao número com papel 'comandos' (o {@code _comando_do_colaborador} do
 * roteamento.py), chamado sob o lock (numero_id, jid) e antes de qualquer conversa. A 12a só garante que esse número nunca abre
 * conversa; o tratamento do comando é da 13.
 */
public interface ComandoDoColaborador {

	/** {@code tipo} é o messageType da Evolution (já dentro de TIPOS_DO_MODULO). */
	void tratar(MensagemRecebida mensagem, String tipo);
}
