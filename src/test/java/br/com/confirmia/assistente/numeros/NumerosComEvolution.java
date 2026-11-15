package br.com.confirmia.assistente.numeros;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Contexto com a EvolutionFalsa viva: {@code assistente.evolution-url} aponta para o servidor do loopback. */
public abstract class NumerosComEvolution extends BaseDeNumeros {

	@DynamicPropertySource
	static void evolutionViva(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> EvolutionFalsa.compartilhada().url());
	}
}
