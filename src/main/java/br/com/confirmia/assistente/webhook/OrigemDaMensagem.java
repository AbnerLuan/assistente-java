package br.com.confirmia.assistente.webhook;

import java.util.Set;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

/** A mensagem foi escrita por um número do bot? (roteamento._de_outro_numero_do_bot e numeros.autor_e_do_bot) */
@Component
class OrigemDaMensagem {

	private final BancoDoWebhook banco;

	OrigemDaMensagem(BancoDoWebhook banco) {
		this.banco = banco;
	}

	boolean deOutroNumeroDoBot(String waMsgId, JsonNode key) {
		return (waMsgId != null && banco.enviadaPorAlgumNumero(waMsgId)) || autorEDoBot(key);
	}

	/**
	 * Em grupo, o autor está em participant/participantAlt; em individual, em remoteJid/remoteJidAlt (o jid de grupo nunca
	 * casa).
	 */
	boolean autorEDoBot(JsonNode key) {
		Set<String> doBot = null;
		for (String campo : new String[] { "participant", "participantAlt", "remoteJid", "remoteJidAlt" }) {
			String id = Jids.identidade(JsonPython.texto(key.get(campo)));
			if (id != null) {
				if (doBot == null) {
					doBot = banco.idsDeTodosOsNumeros();
				}
				if (doBot.contains(id)) {
					return true;
				}
			}
		}
		return false;
	}
}
