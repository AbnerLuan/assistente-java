package br.com.confirmia.assistente.agentes;

import tools.jackson.databind.JsonNode;

/** Atalho para a secao do casos-python.json (o {@code CasosDoPython} guarda a raiz privada). */
final class OraculoDeCasos {

	private OraculoDeCasos() {
	}

	static JsonNode secao(String nome) {
		return CasosDoPython.secao(nome);
	}
}
