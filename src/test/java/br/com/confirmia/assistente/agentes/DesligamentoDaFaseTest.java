package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.context.support.DefaultLifecycleProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA11b.13 (D9, main.py:169-174): as duas pecas da mesma fase esperam o prazo em PARALELO no desligamento do Spring (o
 * asyncio.gather do Python). Com a Central presa (prazo de 12 s, envio de 40 s) e um disparo de lembrete preso no lock (prazo fixo de
 * 20 s), o DefaultLifecycleProcessor do proprio contexto leva ~20 s (o maior), nao ~32 s (a soma). Leva ~20 s de relogio real.
 */
@TestPropertySource(properties = {"assistente.central.intervalo-das-voltas=200ms", "assistente.central.prazo-no-desligamento=12s",
		"assistente.lembretes.tarefas-de-fundo=true", "spring.lifecycle.timeout-per-shutdown-phase=40s"})
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(180)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class DesligamentoDaFaseTest extends BaseDaRotinaViva {

	@Autowired
	private DisparoDeLembretes disparo;
	@Autowired
	private ConfigurableApplicationContext contexto;

	@Test
	void ca11b_13_o_spring_espera_as_duas_pecas_da_fase_em_paralelo_o_maior_prazo_e_nao_a_soma() throws Exception {
		disparo.stop();
		// o lembrete preso: outra conversa (o envio da Central e do dono nao depende do lock dela) e lock seguro pelo teste
		long outra = conv(OUTRO).id();
		long preso = semearLembrete(outra, "preso", agoraMais(-60));
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var dono = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(idPrincipal, OUTRO, () -> {
			segurando.countDown();
			try {
				soltar.await(90, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		disparo.start();
		// a Central presa no envio
		falsa.lembretes.add(item());
		var noEnvio = new CountDownLatch(1);
		evo.antesDeResponderSendText((p, id) -> {
			noEnvio.countDown();
			dormir(40_000);
		});
		rotina.start();
		assertThat(noEnvio.await(15, TimeUnit.SECONDS)).isTrue();
		dormir(500);
		assertThat(rotina.isRunning()).isTrue();
		assertThat(disparo.isRunning()).isTrue();

		long inicio = System.nanoTime();
		contexto.stop(); // o DefaultLifecycleProcessor: para as fases, esperando os callbacks de cada uma
		double segundos = (System.nanoTime() - inicio) / 1e9;
		soltar.countDown();
		dono.join(10_000);

		assertThat(rotina.isRunning()).isFalse();
		assertThat(disparo.isRunning()).isFalse();
		assertThat(log.tem("WARNING", "não terminou em 12 s e foi cancelada")).as(log.tudo()).isTrue();
		assertThat(log.tem("WARNING", "1 disparo(s) de lembrete não terminaram em 20 s e foram cancelados")).as(log.tudo()).isTrue();
		assertThat(segundos).as("espera as duas ao mesmo tempo: ~20 s (o maior), nao ~32 s (a soma)").isBetween(19.0, 28.0);
		assertThat(disparado(preso)).isFalse();
	}

	private boolean disparado(long id) {
		return jdbc.sql("SELECT disparado_em FROM lembrete WHERE id = ?").param(id).query().listOfRows().getFirst()
				.get("disparado_em") != null;
	}

	/** Duas pecas da mesma fase que so implementam stop(): o Spring as espera em serie (o defeito que o stop(Runnable) corrige). */
	static class Peca implements SmartLifecycle {

		private final boolean assincrona;
		private volatile boolean rodando = true;

		Peca(boolean assincrona) {
			this.assincrona = assincrona;
		}

		@Override
		public void start() {
			rodando = true;
		}

		@Override
		public void stop() {
			try {
				Thread.sleep(1500);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			rodando = false;
		}

		@Override
		public void stop(Runnable callback) {
			if (!assincrona) {
				SmartLifecycle.super.stop(callback);
				return;
			}
			Thread.ofPlatform().start(Propaga.run(() -> {
				try {
					stop();
				}
				finally {
					callback.run();
				}
			}));
		}

		@Override
		public boolean isRunning() {
			return rodando;
		}

		@Override
		public int getPhase() {
			return Integer.MAX_VALUE - 1000;
		}
	}

	private static double desligar(boolean assincrona) {
		try (var ctx = new GenericApplicationContext()) {
			var processador = new DefaultLifecycleProcessor();
			processador.setTimeoutPerShutdownPhase(10_000);
			ctx.registerBean("lifecycleProcessor", DefaultLifecycleProcessor.class, () -> processador);
			ctx.registerBean("a", Peca.class, () -> new Peca(assincrona));
			ctx.registerBean("b", Peca.class, () -> new Peca(assincrona));
			ctx.refresh();
			long inicio = System.nanoTime();
			ctx.stop();
			return (System.nanoTime() - inicio) / 1e9;
		}
	}

	// Controle do item 3: o mesmo medidor distingue a soma (so stop()) do maior (stop(Runnable) em thread propria)
	@Test
	void ca11b_13_controle_sem_stop_runnable_o_spring_espera_em_serie_e_com_ele_em_paralelo() {
		double emSerie = desligar(false);
		double emParalelo = desligar(true);
		assertThat(emSerie).as("sem stop(Runnable): 1,5 s + 1,5 s").isBetween(2.8, 6.0);
		assertThat(emParalelo).as("com stop(Runnable): ~1,5 s").isBetween(1.3, 2.6);
	}

	@Test
	void ca11b_13_a_propriedade_de_producao_do_prazo_da_fase_e_de_40_s_menor_que_60_s() throws IOException {
		var props = new Properties();
		try (var in = Files.newBufferedReader(Path.of("src/main/resources/application.properties"))) {
			props.load(in);
		}
		String valor = props.getProperty("spring.lifecycle.timeout-per-shutdown-phase");
		assertThat(valor).isNotNull();
		assertThat(valor.strip()).isEqualTo("40s");
		var prazo = Duration.ofSeconds(Long.parseLong(valor.strip().replace("s", "")));
		assertThat(prazo).isLessThan(Duration.ofSeconds(60)).isGreaterThan(Duration.ofSeconds(20));
	}
}
