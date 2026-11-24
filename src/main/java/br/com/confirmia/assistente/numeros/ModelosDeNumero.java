package br.com.confirmia.assistente.numeros;

import java.util.List;
import java.util.Set;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.numeros.banco.AtualizacaoDeNumero;
import br.com.confirmia.assistente.numeros.banco.Campo;
import br.com.confirmia.assistente.numeros.banco.Destino;
import br.com.confirmia.assistente.numeros.banco.Lids;
import tools.jackson.databind.JsonNode;

/** Os modelos do corpo (rotas.py:1642-1667: NumeroIn, NumeroUpdate, DestinoPadraoIn), validados como o pydantic v2. */
final class ModelosDeNumero {

	static final String PADRAO_INSTANCIA = "^[a-z0-9_-]{1,40}$";
	static final String PADRAO_LID = "^[0-9]{1,30}(@lid)?$";
	static final int LIMITE_NOME = 100;
	private static final Set<String> CAMPOS_DO_UPDATE = Set.of("apelido", "ativo", "destino_padrao", "bot_lid");

	private ModelosDeNumero() {
	}

	record NumeroIn(String instancia, String apelido, Destino destino) {
	}

	/** Campos extras são ignorados. Devolve null (com os erros em `erros`) se algo for inválido. */
	static NumeroIn lerNumeroIn(JsonNode corpo, Erros erros) {
		if (corpo == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		String instancia = null;
		String apelido = null;
		Destino destino = null;
		JsonNode no = obj.get("instancia");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "instancia"), obj);
		}
		else {
			instancia = Pydantic.texto(erros, Pydantic.loc(base, "instancia"), no, false, null, null, PADRAO_INSTANCIA);
		}
		no = obj.get("apelido");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "apelido"), obj);
		}
		else {
			apelido = Pydantic.texto(erros, Pydantic.loc(base, "apelido"), no, true, 1, LIMITE_NOME, null);
		}
		no = obj.get("destino_padrao");
		if (no != null && !no.isNull()) {
			destino = lerDestino(no, Pydantic.loc(base, "destino_padrao"), erros);
		}
		return erros.tamanho() > antes ? null : new NumeroIn(instancia, apelido, destino);
	}

	/** extra="forbid": campo fora dos 4 é `extra_forbidden`. */
	static AtualizacaoDeNumero lerNumeroUpdate(JsonNode corpo, Erros erros) {
		if (corpo == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		Campo<String> apelido = Campo.ausente();
		Campo<Boolean> ativo = Campo.ausente();
		Campo<Destino> destino = Campo.ausente();
		Campo<String> botLid = Campo.ausente();
		if (obj.has("apelido")) {
			String v = Pydantic.texto(erros, Pydantic.loc(base, "apelido"), obj.get("apelido"), true, 1, LIMITE_NOME,
					null);
			apelido = Campo.de(v);
		}
		if (obj.has("ativo")) {
			ativo = Campo.de(Pydantic.booleano(erros, Pydantic.loc(base, "ativo"), obj.get("ativo")));
		}
		if (obj.has("destino_padrao")) {
			JsonNode no = obj.get("destino_padrao");
			destino = Campo.de(no.isNull() ? null : lerDestino(no, Pydantic.loc(base, "destino_padrao"), erros));
		}
		if (obj.has("bot_lid")) {
			JsonNode no = obj.get("bot_lid");
			String v = no.isNull() ? null
					: Pydantic.texto(erros, Pydantic.loc(base, "bot_lid"), no, true, null, null, PADRAO_LID);
			botLid = Campo.de(Lids.normalizarLid(v));
		}
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DO_UPDATE);
		return erros.tamanho() > antes ? null : new AtualizacaoDeNumero(apelido, ativo, destino, botLid);
	}

	private static Destino lerDestino(JsonNode no, List<Object> loc, Erros erros) {
		JsonNode obj = Pydantic.objeto(erros, loc, no);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String tipo = null;
		Long id = null;
		String modulo = null;
		JsonNode campo = obj.get("tipo");
		if (campo == null) {
			Pydantic.faltando(erros, Pydantic.loc(loc, "tipo"), obj);
		}
		else {
			tipo = Pydantic.texto(erros, Pydantic.loc(loc, "tipo"), campo, false, null, null, null);
		}
		campo = obj.get("id");
		if (campo != null && !campo.isNull()) {
			id = Pydantic.inteiro(erros, Pydantic.loc(loc, "id"), campo, 1, Long.MAX_VALUE);
		}
		campo = obj.get("modulo");
		if (campo != null && !campo.isNull()) {
			modulo = Pydantic.texto(erros, Pydantic.loc(loc, "modulo"), campo, false, null, null, null);
		}
		return erros.tamanho() > antes ? null : new Destino(tipo, id, modulo);
	}
}
