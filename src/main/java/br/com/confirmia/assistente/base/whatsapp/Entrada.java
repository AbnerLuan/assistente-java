package br.com.confirmia.assistente.base.whatsapp;

import java.util.LinkedHashMap;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * Mensagem recebida, já normalizada (whatsapp.Entrada): é o que os destinos recebem. {@code timestamp} segue o
 * {@code isinstance(..., int)} do Python: inteiro do JSON (Long, ou BigInteger se não couber), {@code Boolean} se for
 * true/false, senão null.
 */
public record Entrada(String jid, String tipoJid, String autorJid, String autorNome, String tipo, String texto,
		String mensagemId, Object timestamp, JsonNode key, String mimetype, boolean deMim) {

	public Entrada comTexto(String novoTexto, String novoTipo) {
		return new Entrada(jid, tipoJid, autorJid, autorNome, novoTipo, novoTexto, mensagemId, timestamp, key, mimetype, deMim);
	}

	/** O corpo que o serviço recebe (whatsapp.py:117-127), com as chaves nesta ordem. */
	public Map<String, Object> paraServico() {
		var mapa = new LinkedHashMap<String, Object>();
		mapa.put("jid", jid);
		mapa.put("tipo_jid", tipoJid);
		mapa.put("autor_jid", autorJid);
		mapa.put("autor_nome", autorNome);
		mapa.put("tipo", tipo);
		mapa.put("texto", texto);
		mapa.put("mensagem_id", mensagemId);
		mapa.put("timestamp", timestamp);
		return mapa;
	}
}
