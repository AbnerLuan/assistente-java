package br.com.confirmia.assistente.numeros;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Contexto com a Evolution "fora do ar": a URL é a de uma porta fechada (conexão recusada). */
public abstract class NumerosSemEvolution extends BaseDeNumeros {

	private static final String PORTA_FECHADA = EvolutionFalsa.urlFechada();

	@DynamicPropertySource
	static void evolutionRecusando(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> PORTA_FECHADA);
	}
}
