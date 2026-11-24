package br.com.confirmia.assistente.webhook;

import tools.jackson.databind.JsonNode;

/**
 * Mensagem que passou pelo receptor: o que o tratador do PESSOAL ou o módulo de atendimento recebe. {@code data} é o objeto
 * {@code data} do evento da Evolution, sem mexer; os acessores abaixo leem dele o que todo consumidor precisa, com a mesma
 * tolerância de sempre (ausente ou de outro tipo vira vazio), para ninguém reler o JSON.
 */
public record MensagemRecebida(long numeroId, String instancia, Long conversaId, String jid, String autor, String waMsgId,
		boolean deMim, JsonNode data) {

	/** O objeto {@code key} (vazio se faltar). */
	public JsonNode key() {
		return LeituraDoPayload.objeto(data.get("key"));
	}

	/** O {@code messageType}, ou vazio se faltar ou não for texto. */
	public String tipo() {
		String tipo = LeituraDoPayload.texto(data.get("messageType"));
		return tipo == null ? "" : tipo;
	}

	/** O {@code pushName} cru (sem limpar), ou null se faltar ou não for texto. */
	public String nomeBruto() {
		return LeituraDoPayload.texto(data.get("pushName"));
	}

	/** O {@code key.id}, ou vazio se faltar ou não for texto. */
	public String idNoPayload() {
		String id = LeituraDoPayload.texto(key().get("id"));
		return id == null ? "" : id;
	}

	/** O texto de {@code conversation} ou {@code extendedTextMessage.text}; vazio se não houver. */
	public String textoSimples() {
		return LeituraDoPayload.textoSimples(data);
	}
}
