package br.com.confirmia.assistente.atendimento;

/**
 * A conversa como o módulo a lê ({@code db.conversa_por_jid}): só o que o atendimento usa. Sempre achada por
 * (numero_id, jid) ou por id, nunca só pelo jid (garantia 3).
 */
public record ConversaDoModulo(long id, long numeroId, String jid, String apelido, boolean autorizada, String destinoTipo,
		String destinoModulo) {
}
