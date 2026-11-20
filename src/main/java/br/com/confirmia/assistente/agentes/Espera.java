package br.com.confirmia.assistente.agentes;

import java.time.Duration;

/** A espera entre as retentativas da Anthropic (D2): injetável, para os testes não dormirem. */
public interface Espera {

	void dormir(Duration duracao);
}
