package br.com.confirmia.assistente.agentes;

import java.util.Map;

import br.com.confirmia.assistente.base.banco.BooleanoDoBanco;

/**
 * A conversa como o cérebro a lê no começo do turno (o {@code conversa} dict do Python): o que o system prompt, as ferramentas e
 * a memória usam. {@code criadaEm} serve para saber, depois de uma chamada demorada, se é a mesma conversa.
 */
public record DadosDaConversa(long id, String jid, String tipoJid, String apelido, boolean responderSempre, String resumo,
		String criadaEm, String destinoTipo, Long destinoId) {

	public boolean grupo() {
		return "grupo".equals(tipoJid);
	}

	/** A linha de {@code conversa} (SELECT *). */
	static DadosDaConversa de(Map<String, Object> linha) {
		Object destino = linha.get("destino_id");
		Object responder = linha.get("responder_sempre");
		return new DadosDaConversa(((Number) linha.get("id")).longValue(), (String) linha.get("jid"),
				(String) linha.get("tipo_jid"), (String) linha.get("apelido"),
				BooleanoDoBanco.de(responder), (String) linha.get("resumo"), (String) linha.get("criada_em"),
				(String) linha.get("destino_tipo"), destino instanceof Number n ? n.longValue() : null);
	}
}
