package br.com.confirmia.assistente.atendimento;

import java.util.Set;

import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.webhook.MensagemRecebida;
import tools.jackson.databind.JsonNode;

/**
 * O encaixe da spec 13 (D5): a mensagem de um colaborador ao número com papel 'comandos' (o {@code _comando_do_colaborador} do
 * roteamento.py), chamado sob o lock (numero_id, jid) e antes de qualquer conversa. A 12a só garante que esse número nunca abre
 * conversa; o tratamento do comando é da 13b ({@link ComandosDoColaborador}).
 */
public interface ComandoDoColaborador {

	/** O que o processador do módulo oferece ao comando: os ids do número e a entrada da mensagem (o áudio só é baixado aqui). */
	interface EntradasDoModulo {

		Set<String> idsDoNumero(Numero numero);

		Entrada entradaDoModulo(Numero numero, JsonNode data, JsonNode key, String jid, Set<String> ids, boolean deMim);
	}

	/** {@code tipo} é o messageType da Evolution (já dentro de TIPOS_DO_MODULO). */
	void tratar(Numero numero, MensagemRecebida mensagem, String tipo, EntradasDoModulo entradas);
}
