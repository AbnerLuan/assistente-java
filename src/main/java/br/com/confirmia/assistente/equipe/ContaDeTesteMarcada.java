package br.com.confirmia.assistente.equipe;

import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/**
 * O corpo de {@code PUT /api/equipe/clientes/{id}/conta-de-teste} (spec X, lote 6, DX20.3): {@code conta_de_teste} (marcar ou tirar a marca) e {@code motivo} (3 a 500 caracteres,
 * obrigatório). Campo extra é proibido (422, no padrão da ADR-005).
 */
record ContaDeTesteMarcada(boolean contaDeTeste, String motivo) {

	static final int MOTIVO_MINIMO = 3;
	static final int MOTIVO_MAXIMO = 500;
	private static final Set<String> CAMPOS = Set.of("conta_de_teste", "motivo");

	static @Nullable ContaDeTesteMarcada ler(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode objeto = Pydantic.objeto(erros, base, corpo);
		if (objeto == null) {
			return null;
		}
		int antes = erros.tamanho();
		Boolean marcada = null;
		if (objeto.has("conta_de_teste")) {
			marcada = Pydantic.booleano(erros, Pydantic.loc(base, "conta_de_teste"), objeto.get("conta_de_teste"));
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "conta_de_teste"));
		}
		String motivo = null;
		if (objeto.has("motivo")) {
			motivo = Pydantic.texto(erros, Pydantic.loc(base, "motivo"), objeto.get("motivo"), true, MOTIVO_MINIMO, MOTIVO_MAXIMO, null);
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "motivo"));
		}
		Pydantic.extraProibido(erros, base, objeto, CAMPOS);
		if (erros.tamanho() > antes || marcada == null || motivo == null) {
			return null;
		}
		return new ContaDeTesteMarcada(marcada, motivo);
	}
}
