package br.com.confirmia.assistente.atendimento.sugestoes;

import java.util.List;
import java.util.Set;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/** Os modelos de entrada das sugestões (rotas.py:638-645 e :779-785). */
final class ModelosDeSugestao {

	static final List<String> ACOES = List.of("responder", "nao_responder", "transferir");
	static final List<String> AVALIACOES = List.of("boa", "aceitavel", "ruim");
	static final int LIMITE_NOTA = 1000;

	/** {@code AvaliacaoIn}: {@code nota} já aparada pelo strip do pydantic; vazia vira null na gravação. */
	record AvaliacaoIn(String avaliacao, String nota) {
	}

	private ModelosDeSugestao() {
	}

	static AvaliacaoIn lerAvaliacaoIn(JsonNode corpo, Erros erros) {
		if (corpo == null) {
			return null;
		}
		JsonNode obj = Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String avaliacao = null;
		String nota = null;
		JsonNode no = obj.get("avaliacao");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc("body", "avaliacao"), obj);
		}
		else {
			avaliacao = Pydantic.literal(erros, Pydantic.loc("body", "avaliacao"), no, AVALIACOES);
		}
		no = obj.get("nota");
		if (no != null && !no.isNull()) {
			var loc = Pydantic.loc("body", "nota");
			if (!Pydantic.surrogateSolto(erros, loc, no)) {
				nota = Pydantic.texto(erros, loc, no, true, null, LIMITE_NOTA, null);
			}
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, Set.of("avaliacao", "nota"));
		return erros.tamanho() > antes ? null : new AvaliacaoIn(avaliacao, nota);
	}
}
