package br.com.confirmia.assistente.painel;

import java.util.List;


/**
 * Regra única de "o modelo aceita ferramenta forçada" (spec fix-modelos-sem-forcado). Pela documentação da Anthropic
 * (Forcing tool use), Sonnet 5.5, Opus 5.5, Fable 5.1/5.2 e Mythos 5.1/5.2 devolvem HTTP 400 para {@code tool_choice}
 * {@code any}/{@code tool} (e os 5.5 também para {@code thinking: disabled}). O atendimento força {@code decidir}, então
 * esses modelos não servem a ele. O casamento é por prefixo do id, o que cobre sufixo de data.
 */
public final class ModeloComFerramentaForcada {

	/** Prefixos recusados. Um id só casa se terminar aqui ou continuar com "-" (claude-opus-5 não casa com claude-opus-5-5). */
	static final List<String> RECUSADOS = List.of("claude-sonnet-5-5", "claude-opus-5-5", "claude-fable-5-1", "claude-fable-5-2",
			"claude-mythos-5-1", "claude-mythos-5-2");

	private ModeloComFerramentaForcada() {
	}

	public static boolean aceita(String id) {
		if (id == null) {
			return true;
		}
		for (String prefixo : RECUSADOS) {
			if (id.equals(prefixo) || id.startsWith(prefixo + "-")) {
				return false;
			}
		}
		return true;
	}

	public static List<Modelo> filtrar(List<Modelo> lista) {
		return lista.stream().filter(m -> aceita(m.id())).toList();
	}
}
