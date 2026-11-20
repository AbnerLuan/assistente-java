package br.com.confirmia.assistente.agentes;

import java.util.ArrayList;
import java.util.List;

import br.com.confirmia.assistente.nucleo.Erros;
import br.com.confirmia.assistente.nucleo.Pydantic;
import tools.jackson.databind.JsonNode;

/** O corpo do agente (rotas.py:1088-1094, AgenteIn), validado como o pydantic v2. */
final class ModelosDeAgente {

	static final String MODELO_PADRAO = "claude-sonnet-5";

	private ModelosDeAgente() {
	}

	record AgenteIn(String nome, String systemPrompt, String modelo, List<String> ferramentas, boolean ativo) {
	}

	/** Campos extras são ignorados. Devolve null (com os erros em `erros`) se algo for inválido. */
	static AgenteIn lerAgenteIn(JsonNode corpo, Erros erros) {
		if (corpo == null) {
			return null;
		}
		int antes = erros.tamanho();
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		String nome = null;
		String prompt = null;
		String modelo = MODELO_PADRAO;
		var ferramentas = new ArrayList<String>();
		boolean ativo = true;
		JsonNode no = obj.get("nome");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "nome"), obj);
		}
		else if (!Pydantic.surrogateSolto(erros, Pydantic.loc(base, "nome"), no)) {
			nome = Pydantic.texto(erros, Pydantic.loc(base, "nome"), no, true, 1, 100, null);
		}
		no = obj.get("system_prompt");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc(base, "system_prompt"), obj);
		}
		else if (!Pydantic.surrogateSolto(erros, Pydantic.loc(base, "system_prompt"), no)) {
			prompt = Pydantic.texto(erros, Pydantic.loc(base, "system_prompt"), no, true, 1, null, null);
		}
		no = obj.get("modelo");
		if (no != null) {
			modelo = Pydantic.texto(erros, Pydantic.loc(base, "modelo"), no, false, null, null, null);
		}
		no = obj.get("ferramentas");
		if (no != null) {
			if (!no.isArray()) {
				erros.adicionar("list_type", Pydantic.loc(base, "ferramentas"), "Input should be a valid list", no);
			}
			else {
				var loc = Pydantic.loc(base, "ferramentas");
				for (int i = 0; i < no.size(); i++) {
					String item = Pydantic.texto(erros, Pydantic.loc(loc, i), no.get(i), false, null, null, null);
					if (item != null) {
						ferramentas.add(item);
					}
				}
			}
		}
		no = obj.get("ativo");
		if (no != null) {
			Boolean valor = Pydantic.booleano(erros, Pydantic.loc(base, "ativo"), no);
			if (valor != null) {
				ativo = valor;
			}
		}
		return erros.tamanho() > antes ? null : new AgenteIn(nome, prompt, modelo, ferramentas, ativo);
	}

}
