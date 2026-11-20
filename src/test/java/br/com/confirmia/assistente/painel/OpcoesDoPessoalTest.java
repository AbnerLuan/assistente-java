package br.com.confirmia.assistente.painel;

import java.util.List;

/** CA05.3 / D8 no PESSOAL: web_search, lembretes, historico, central; destinos AGENTE e SERVICO (roteamento.py:241-252). */
class OpcoesDoPessoalTest extends OpcoesBase {

	@Override
	protected List<String> ferramentasEsperadas() {
		return List.of("web_search", "lembretes", "historico", "central");
	}

	@Override
	protected List<String> tiposEsperados() {
		return List.of("AGENTE", "SERVICO");
	}
}
