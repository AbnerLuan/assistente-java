package br.com.confirmia.assistente.conversas;

import java.util.List;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.numeros.banco.Campo;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import tools.jackson.databind.JsonNode;

/**
 * Os corpos das conversas (rotas.py:1411-1621: ConversaIn, ConversaUpdate, DestinoIn, FatoIn, PerfilIn e ResumoIn),
 * validados como o pydantic v2: campo extra é ignorado, e o erro é um por campo, na ordem do modelo.
 */
final class ModelosDeConversa {

	static final int LIMITE_RESUMO = 8000;

	private ModelosDeConversa() {
	}

	record ConversaIn(String jid, Long numeroId, String apelido, String destinoTipo, Long destinoId, String destinoModulo,
			boolean autorizada, boolean responderSempre) {
	}

	/** Só o que veio no corpo: ausente = null no booleano e {@code Campo.ausente()} nos outros. */
	record ConversaUpdate(Campo<String> apelido, Boolean autorizada, Boolean responderSempre, Campo<Double> limiteDiarioUsd) {
	}

	record DestinoIn(String tipo, Long id, String modulo) {
	}

	/** O que sobra de um corpo que não é objeto: null, com o erro em `erros`. */
	private static JsonNode objeto(JsonNode corpo, Erros erros) {
		return corpo == null ? null : Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
	}

	/** O {@code Apelido}: passa por limpar_nome, e o que ficou vazio (ou veio vazio) vira null. */
	private static String apelido(Erros erros, List<Object> loc, JsonNode no) {
		if (no.isNull()) {
			return null;
		}
		String texto = Pydantic.texto(erros, loc, no, false, null, null, null);
		if (texto == null || texto.isEmpty()) {
			return null;
		}
		String limpo = Jids.limparNome(texto);
		return limpo.isEmpty() ? null : limpo;
	}

	/** Texto opcional ({@code str | None}). */
	private static String textoOuNulo(Erros erros, List<Object> loc, JsonNode no) {
		return no.isNull() ? null : Pydantic.texto(erros, loc, no, false, null, null, null);
	}

	/** {@code Id | None}. */
	private static Long idOuNulo(Erros erros, List<Object> loc, JsonNode no) {
		return no.isNull() ? null : Pydantic.inteiro(erros, loc, no, 1, Long.MAX_VALUE);
	}

	static ConversaIn lerConversaIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		String jid = null;
		Long numeroId = null;
		String apelido = null;
		String tipo = null;
		Long destinoId = null;
		String modulo = null;
		boolean autorizada = true;
		boolean responderSempre = false;
		JsonNode no = obj.get("jid");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "jid"), obj);
		}
		else {
			jid = Pydantic.texto(erros, Pydantic.loc(base, "jid"), no, false, null, null, null);
		}
		if ((no = obj.get("numero_id")) != null) {
			numeroId = idOuNulo(erros, Pydantic.loc(base, "numero_id"), no);
		}
		if ((no = obj.get("apelido")) != null) {
			apelido = apelido(erros, Pydantic.loc(base, "apelido"), no);
		}
		no = obj.get("destino_tipo");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "destino_tipo"), obj);
		}
		else {
			tipo = Pydantic.texto(erros, Pydantic.loc(base, "destino_tipo"), no, false, null, null, null);
		}
		if ((no = obj.get("destino_id")) != null) {
			destinoId = idOuNulo(erros, Pydantic.loc(base, "destino_id"), no);
		}
		if ((no = obj.get("destino_modulo")) != null) {
			modulo = textoOuNulo(erros, Pydantic.loc(base, "destino_modulo"), no);
		}
		if ((no = obj.get("autorizada")) != null) {
			Boolean valor = Pydantic.booleano(erros, Pydantic.loc(base, "autorizada"), no);
			autorizada = valor != null && valor;
		}
		if ((no = obj.get("responder_sempre")) != null) {
			Boolean valor = Pydantic.booleano(erros, Pydantic.loc(base, "responder_sempre"), no);
			responderSempre = valor != null && valor;
		}
		return erros.tamanho() > antes ? null : new ConversaIn(jid, numeroId, apelido, tipo, destinoId, modulo, autorizada,
				responderSempre);
	}

	static ConversaUpdate lerConversaUpdate(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		Campo<String> apelido = Campo.ausente();
		Boolean autorizada = null;
		Boolean responderSempre = null;
		Campo<Double> limite = Campo.ausente();
		if (obj.has("apelido")) {
			apelido = Campo.de(apelido(erros, Pydantic.loc(base, "apelido"), obj.get("apelido")));
		}
		if (obj.has("autorizada")) {
			autorizada = Pydantic.booleano(erros, Pydantic.loc(base, "autorizada"), obj.get("autorizada"));
		}
		if (obj.has("responder_sempre")) {
			responderSempre = Pydantic.booleano(erros, Pydantic.loc(base, "responder_sempre"), obj.get("responder_sempre"));
		}
		if (obj.has("limite_diario_usd")) {
			JsonNode no = obj.get("limite_diario_usd");
			limite = Campo.de(no.isNull() ? null
					: Pydantic.realEstrito(erros, Pydantic.loc(base, "limite_diario_usd"), no, 0.0));
		}
		return erros.tamanho() > antes ? null : new ConversaUpdate(apelido, autorizada, responderSempre, limite);
	}

	static DestinoIn lerDestinoIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		String tipo = null;
		Long id = null;
		String modulo = null;
		JsonNode no = obj.get("tipo");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "tipo"), obj);
		}
		else {
			tipo = Pydantic.texto(erros, Pydantic.loc(base, "tipo"), no, false, null, null, null);
		}
		if ((no = obj.get("id")) != null) {
			id = idOuNulo(erros, Pydantic.loc(base, "id"), no);
		}
		if ((no = obj.get("modulo")) != null) {
			modulo = textoOuNulo(erros, Pydantic.loc(base, "modulo"), no);
		}
		return erros.tamanho() > antes ? null : new DestinoIn(tipo, id, modulo);
	}

	/** Um texto obrigatório; {@code strip} e os limites do campo (o pydantic recusa surrogate solto onde há restrição). */
	static String lerTexto(JsonNode corpo, Erros erros, String campo, boolean strip, Integer minimo, Integer maximo) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		var loc = Pydantic.loc("body", campo);
		JsonNode no = obj.get(campo);
		if (no == null) {
			Pydantic.faltando(erros, loc, obj);
			return null;
		}
		if ((strip || minimo != null || maximo != null) && Pydantic.surrogateSolto(erros, loc, no)) {
			return null;
		}
		return Pydantic.texto(erros, loc, no, strip, minimo, maximo, null);
	}
}
