package br.com.confirmia.assistente.atendimento.painel;

import java.time.Duration;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** A espera de produção: 20 s ({@code envio.ESPERA_LOCK_S}). */
@Component
@NoPerfilAtendimento
class EsperaDoLockReal implements EsperaDoLockDoEnvio {

	@Override
	public Duration espera() {
		return Duration.ofSeconds(20);
	}
}
