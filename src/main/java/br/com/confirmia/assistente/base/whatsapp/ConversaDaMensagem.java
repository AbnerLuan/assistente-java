package br.com.confirmia.assistente.base.whatsapp;

/** A conversa como o tratador a leu, já sob o lock (db.conversa_por_jid): o que o destino e o limite diário usam. */
public record ConversaDaMensagem(long id, String jid, String tipoJid, boolean autorizada, boolean responderSempre,
		String destinoTipo, Long destinoId, Double limiteDiarioUsd, String limiteAvisadoEm) {
}
