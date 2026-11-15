package br.com.confirmia.assistente.webhook;

import tools.jackson.databind.JsonNode;

/** Mensagem que passou pelo receptor (spec 03): o que o tratador ou o módulo de atendimento recebe. */
public record MensagemRecebida(long numeroId, String instancia, Long conversaId, String jid, String autor, String waMsgId,
		boolean deMim, JsonNode data) {
}
