package br.com.confirmia.assistente.atendimento.painel;

import java.time.Duration;

import br.com.confirmia.assistente.atendimento.EsperaDoLockDoEnvio;

/**
 * A espera do lock da conversa no envio pelo painel (ESPERA_LOCK_S = 20 s no Python), injetavel: os testes de
 * conversa_ocupada usam uma espera curta. Implementa a interface {@link EsperaDoLockDoEnvio} (producao, spec 14, "Interface
 * esperada pelos testes").
 */
public class EsperaDoLockDeTeste implements EsperaDoLockDoEnvio {

	public volatile Duration espera = Duration.ofSeconds(20);

	@Override
	public Duration espera() {
		return espera;
	}
}
