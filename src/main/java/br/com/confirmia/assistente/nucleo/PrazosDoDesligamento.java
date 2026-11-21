package br.com.confirmia.assistente.nucleo;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.context.WebServerGracefulShutdownLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.context.support.DefaultLifecycleProcessor;

/**
 * Os prazos do desligamento ordenado (spec 18b, D9): o servidor gracioso e a drenagem do webhook dividem 25 s, os lembretes e a
 * Central têm 20 s mais 10 s de cancelamento, e o gravador de logs 5 s, por último. O pior caso (60 s) tem de caber no
 * stop_grace_period do compose (18c).
 */
public final class PrazosDoDesligamento {

	public static final Duration PRAZO_HTTP_E_WEBHOOK = Duration.ofSeconds(25);
	public static final Duration PRAZO_LEMBRETES = Duration.ofSeconds(30);
	public static final Duration PRAZO_LOGS = Duration.ofSeconds(5);
	public static final Duration PIOR_CASO = PRAZO_HTTP_E_WEBHOOK.plus(PRAZO_LEMBRETES).plus(PRAZO_LOGS);

	/** A fase dos lembretes e da Central (DisparoDeLembretes e RotinaDaCentral). */
	private static final int FASE_DOS_LEMBRETES = Integer.MAX_VALUE - 1000;

	private PrazosDoDesligamento() {
	}

	/** O prazo vale por fase (DefaultLifecycleProcessor): nenhuma fase espera mais que o seu. */
	@Configuration
	static class PrazosPorFase {

		@Bean(name = AbstractApplicationContext.LIFECYCLE_PROCESSOR_BEAN_NAME)
		static DefaultLifecycleProcessor processadorDeCicloDeVida(
				@Value("${spring.lifecycle.timeout-per-shutdown-phase:30s}") Duration prazoDasOutrasFases) {
			// A propriedade (40 s em produção) vale para as fases sem prazo próprio; as duas abaixo, não
			var processador = new DefaultLifecycleProcessor();
			processador.setTimeoutPerShutdownPhase(prazoDasOutrasFases.toMillis());
			processador.setTimeoutsForShutdownPhases(Map.of(WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE,
					PRAZO_HTTP_E_WEBHOOK.toMillis(), FASE_DOS_LEMBRETES, PRAZO_LEMBRETES.toMillis()));
			return processador;
		}
	}
}
