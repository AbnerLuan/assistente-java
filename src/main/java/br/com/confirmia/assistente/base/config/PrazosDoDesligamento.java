package br.com.confirmia.assistente.base.config;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.server.context.WebServerGracefulShutdownLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.context.support.DefaultLifecycleProcessor;
import org.springframework.core.env.Environment;

/**
 * Os prazos do desligamento ordenado (spec 18b, D9): o servidor gracioso e a drenagem do webhook dividem 25 s, os lembretes e a
 * Central têm 20 s mais 10 s de cancelamento, e o gravador de logs 5 s, por último. O pior caso (60 s) tem de caber no
 * stop_grace_period do compose (18c).
 *
 * <p>
 * No perfil ATENDIMENTO (spec 19a, D5) entram mais três fases: o agendador (MAX-2100, 20 s: os 15 s de espera dos envios mais 5 s para
 * cancelar e gravar o batimento), os comandos do colaborador (MAX-2200, 5 s) e o gravador de logs (a fase mínima, 5 s). O pior caso é
 * de 85 s, e o stop_grace_period do serviço é de 100 s. A subida recusa uma {@value #PROPRIEDADE_DA_ESPERA} acima de
 * {@code PRAZO_AGENDADOR - 5 s}.
 */
public final class PrazosDoDesligamento {

	public static final Duration PRAZO_HTTP_E_WEBHOOK = Duration.ofSeconds(25);
	public static final Duration PRAZO_LEMBRETES = Duration.ofSeconds(30);
	public static final Duration PRAZO_LOGS = Duration.ofSeconds(5);
	public static final Duration PIOR_CASO = PRAZO_HTTP_E_WEBHOOK.plus(PRAZO_LEMBRETES).plus(PRAZO_LOGS);
	public static final Duration PRAZO_AGENDADOR = Duration.ofSeconds(20);
	public static final Duration PRAZO_COMANDOS = Duration.ofSeconds(5);
	public static final Duration PIOR_CASO_ATENDIMENTO = PRAZO_HTTP_E_WEBHOOK.plus(PRAZO_LEMBRETES).plus(PRAZO_AGENDADOR)
			.plus(PRAZO_COMANDOS).plus(PRAZO_LOGS);

	static final String PROPRIEDADE_DA_ESPERA = "assistente.atendimento.espera-envio-no-desligamento";
	/** Sobra do prazo do agendador depois da espera dos envios: cancelar o que passou do prazo e gravar o batimento. */
	private static final Duration FOLGA_DO_AGENDADOR = Duration.ofSeconds(5);

	/** A fase dos lembretes e da Central (DisparoDeLembretes e RotinaDaCentral). */
	private static final int FASE_DOS_LEMBRETES = Integer.MAX_VALUE - 1000;
	/** O Agendador e os ComandosDoColaborador (perfil ATENDIMENTO). */
	private static final int FASE_DO_AGENDADOR = Integer.MAX_VALUE - 2100;
	private static final int FASE_DOS_COMANDOS = Integer.MAX_VALUE - 2200;

	private PrazosDoDesligamento() {
	}

	/** O prazo vale por fase (DefaultLifecycleProcessor): nenhuma fase espera mais que o seu. */
	@Configuration
	static class PrazosPorFase {

		@Bean(name = AbstractApplicationContext.LIFECYCLE_PROCESSOR_BEAN_NAME)
		static DefaultLifecycleProcessor processadorDeCicloDeVida(Environment ambiente) {
			// A propriedade (40 s em produção) vale para as fases sem prazo próprio; as abaixo, não
			Duration prazoDasOutrasFases = Binder.get(ambiente).bind("spring.lifecycle.timeout-per-shutdown-phase", Duration.class)
					.orElse(Duration.ofSeconds(30));
			var processador = new DefaultLifecycleProcessor();
			processador.setTimeoutPerShutdownPhase(prazoDasOutrasFases.toMillis());
			var prazos = new HashMap<Integer, Long>();
			prazos.put(WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE, PRAZO_HTTP_E_WEBHOOK.toMillis());
			prazos.put(FASE_DOS_LEMBRETES, PRAZO_LEMBRETES.toMillis());
			if (noPerfilAtendimento(ambiente)) {
				conferirEspera(ambiente);
				prazos.put(FASE_DO_AGENDADOR, PRAZO_AGENDADOR.toMillis());
				prazos.put(FASE_DOS_COMANDOS, PRAZO_COMANDOS.toMillis());
				// O gravador de logs (RegistroDoServidor) é a última fase a parar
				prazos.put(Integer.MIN_VALUE, PRAZO_LOGS.toMillis());
			}
			processador.setTimeoutsForShutdownPhases(prazos);
			return processador;
		}

		private static boolean noPerfilAtendimento(Environment ambiente) {
			String valor = ambiente.getProperty("assistente.perfil", Perfil.PESSOAL);
			return Perfil.ATENDIMENTO.equals(valor == null ? "" : valor.strip());
		}

		/** A espera dos envios mais a folga cabe no prazo do agendador; senão a subida falha, citando a propriedade. */
		private static void conferirEspera(Environment ambiente) {
			Duration espera = Binder.get(ambiente).bind(PROPRIEDADE_DA_ESPERA, Duration.class).orElse(null);
			Duration teto = PRAZO_AGENDADOR.minus(FOLGA_DO_AGENDADOR);
			if (espera != null && espera.compareTo(teto) > 0) {
				throw new IllegalStateException(PROPRIEDADE_DA_ESPERA + " não pode passar de " + teto.toSeconds()
						+ " s (o prazo do agendador no desligamento é de " + PRAZO_AGENDADOR.toSeconds() + " s, com "
						+ FOLGA_DO_AGENDADOR.toSeconds() + " s para cancelar e gravar o batimento)");
			}
		}
	}
}
