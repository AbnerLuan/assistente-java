package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA11b.13 (D9, main.py:169-174, o asyncio.gather): o {@code stop(Runnable)} da RotinaDaCentral e do DisparoDeLembretes liga
 * parar/rodando na hora, espera o prazo numa thread propria e so depois chama o callback; o callback sai mesmo se o stop interno
 * lancar; e as pecas sao reiniciaveis. Prazo da Central de 1 s (por propriedade); o do DisparoDeLembretes e fixo (20 s) e aqui
 * nunca e esgotado: o disparo preso e solto pelo teste.
 */
@TestPropertySource(properties = {"assistente.central.intervalo-das-voltas=200ms", "assistente.central.prazo-no-desligamento=1s",
		"assistente.lembretes.tarefas-de-fundo=true"})
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(180)
class DesligamentoEmParaleloPecasTest extends BaseDaRotinaViva {

	@Autowired
	private DisparoDeLembretes disparo;

	@BeforeEach
	void quietarOsLembretes() {
		disparo.stop();
	}

	@AfterEach
	void pararOsLembretes() {
		disparo.stop();
	}

	private boolean disparado(long id) {
		return jdbc.sql("SELECT disparado_em FROM lembrete WHERE id = ?").param(id).query().listOfRows().getFirst()
				.get("disparado_em") != null;
	}

	/** Segura o lock da conversa do dono ate o teste soltar: o disparo de lembrete dela fica preso esperando o lock. */
	private Thread segurarLock(CountDownLatch segurando, CountDownLatch soltar) {
		return Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(idPrincipal, DONO, () -> {
			segurando.countDown();
			try {
				soltar.await(60, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
	}

	private void envioPreso(CountDownLatch noEnvio, long ms) {
		evo.antesDeResponderSendText((p, id) -> {
			noEnvio.countDown();
			dormir(ms);
		});
	}

	// --- 1 e 2: a Central ---

	@Test
	void ca11b_13_central_stop_callback_retorna_sem_bloquear_e_o_callback_so_vem_depois_do_cancelamento() throws Exception {
		falsa.lembretes.add(item(7, "A", LEMB));
		falsa.lembretes.add(item(8, "B", LEMB));
		var noEnvio = new CountDownLatch(1);
		envioPreso(noEnvio, 6000);
		rotina.start();
		assertThat(noEnvio.await(15, TimeUnit.SECONDS)).isTrue();
		var callback = new CountDownLatch(1);
		var quando = new AtomicLong();
		long inicio = System.nanoTime();
		rotina.stop(() -> {
			quando.set(System.nanoTime());
			callback.countDown();
		});
		double retorno = (System.nanoTime() - inicio) / 1e9;
		assertThat(retorno).as("stop(callback) nao espera o prazo de 1 s").isLessThan(0.5);
		assertThat(callback.await(300, TimeUnit.MILLISECONDS)).as("o callback nao sai com a volta ainda em curso").isFalse();
		assertThat(callback.await(8, TimeUnit.SECONDS)).isTrue();
		double ate = (quando.get() - inicio) / 1e9;
		assertThat(ate).as("callback so depois do prazo de 1 s, antes dos 6 s do envio").isBetween(0.9, 4.5);
		assertThat(log.tem("WARNING", "não terminou em 1 s e foi cancelada")).as(String.join("\n", log.linhas())).isTrue();
		assertThat(falsa.marcados).isEmpty();
	}

	@Test
	void ca11b_13_central_isRunning_falso_logo_apos_o_stop_e_o_laco_nao_dispara_mais() throws Exception {
		falsa.lembretes.add(item(7, "A", LEMB));
		falsa.lembretes.add(item(8, "B", LEMB));
		var noEnvio = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		evo.antesDeResponderSendText((p, id) -> {
			noEnvio.countDown();
			try {
				soltar.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
		});
		rotina.start();
		assertThat(rotina.isRunning()).isTrue();
		assertThat(noEnvio.await(15, TimeUnit.SECONDS)).isTrue();
		var callback = new CountDownLatch(1);
		rotina.stop(callback::countDown);
		assertThat(rotina.isRunning()).as("falso na hora, sem esperar o prazo").isFalse();
		int consultas = consultasDeLembrete();
		int envios = tentativas();
		soltar.countDown();
		assertThat(callback.await(8, TimeUnit.SECONDS)).isTrue();
		dormir(800); // quatro intervalos de 200 ms
		assertThat(consultasDeLembrete()).as("nenhuma volta nova depois do stop").isEqualTo(consultas);
		assertThat(tentativas()).as("o item B nao comeca").isEqualTo(envios);
		assertThat(textos()).containsExactly("Lembrete: A");
	}

	// --- 1 e 2: os lembretes ---

	@Test
	void ca11b_13_lembretes_stop_callback_retorna_sem_bloquear_callback_so_com_o_disparo_terminado_e_laco_parado() throws Exception {
		long c = convDoDono().id();
		long primeiro = semearLembrete(c, "primeiro", agoraMais(-60));
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var dono = segurarLock(segurando, soltar);
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		disparo.start();
		assertThat(disparo.isRunning()).isTrue();
		dormir(800); // o laco ja disparou o ciclo; o disparo espera o lock
		var callback = new CountDownLatch(1);
		long inicio = System.nanoTime();
		disparo.stop(callback::countDown);
		double retorno = (System.nanoTime() - inicio) / 1e9;
		assertThat(retorno).as("stop(callback) nao espera os disparos").isLessThan(0.5);
		assertThat(disparo.isRunning()).isFalse();
		long segundo = semearLembrete(c, "segundo", agoraMais(-60));
		assertThat(callback.await(1, TimeUnit.SECONDS)).as("o callback espera o disparo em andamento").isFalse();
		assertThat(disparado(primeiro)).isFalse();
		soltar.countDown();
		assertThat(callback.await(10, TimeUnit.SECONDS)).isTrue();
		dono.join(10_000);
		assertThat(disparado(primeiro)).as("o disparo em curso terminou dentro do prazo").isTrue();
		dormir(500);
		assertThat(disparado(segundo)).as("o laco parado nao dispara o seguinte").isFalse();
		assertThat(log.tem("WARNING", "não terminaram")).isFalse();
	}

	// --- 4: o callback sai mesmo se o stop interno lancar ---

	@Test
	void ca11b_13_central_callback_chamado_mesmo_se_o_stop_interno_lancar() throws Exception {
		var espiao = spy(rotina);
		doThrow(new IllegalStateException("falha sintetica")).when(espiao).stop();
		var callback = new CountDownLatch(1);
		espiao.stop(callback::countDown);
		assertThat(callback.await(5, TimeUnit.SECONDS)).isTrue();
	}

	@Test
	void ca11b_13_lembretes_callback_chamado_mesmo_se_o_stop_interno_lancar() throws Exception {
		var espiao = spy(disparo);
		doThrow(new IllegalStateException("falha sintetica")).when(espiao).stop();
		var callback = new CountDownLatch(1);
		espiao.stop(callback::countDown);
		assertThat(callback.await(5, TimeUnit.SECONDS)).isTrue();
	}

	// --- 5: reiniciaveis ---

	@Test
	void ca11b_13_central_reiniciavel_start_depois_de_stop_callback_volta_a_rodar() throws Exception {
		rotina.start();
		var callback = new CountDownLatch(1);
		rotina.stop(callback::countDown);
		assertThat(callback.await(8, TimeUnit.SECONDS)).isTrue();
		assertThat(rotina.isRunning()).isFalse();
		int antes = consultasDeLembrete();
		rotina.start();
		assertThat(rotina.isRunning()).isTrue();
		aguardar(() -> consultasDeLembrete() > antes, 15);
	}

	@Test
	void ca11b_13_lembretes_reiniciavel_start_depois_de_stop_callback_volta_a_rodar() throws Exception {
		disparo.start();
		var callback = new CountDownLatch(1);
		disparo.stop(callback::countDown);
		assertThat(callback.await(8, TimeUnit.SECONDS)).isTrue();
		assertThat(disparo.isRunning()).isFalse();
		long c = convDoDono().id();
		long l = semearLembrete(c, "volta", agoraMais(-60));
		disparo.start();
		assertThat(disparo.isRunning()).isTrue();
		aguardar(() -> disparado(l), 15);
		assertThat(textos()).anyMatch(t -> t.endsWith("Lembrete: volta"));
	}
}
