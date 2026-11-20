package br.com.confirmia.assistente.canal;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/** {@link BaseDeEnvio} com a EvolutionFalsa viva: {@code assistente.evolution-url} aponta para o servidor do loopback. */
public abstract class BaseComEvolution extends BaseDeEnvio {

	@DynamicPropertySource
	static void evolutionViva(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> EvolutionFalsa.compartilhada().url());
	}
}
