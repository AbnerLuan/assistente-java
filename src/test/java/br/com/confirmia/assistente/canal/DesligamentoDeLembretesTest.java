package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.28 (D14, main.py:157-170), o desligamento: para o laço primeiro, espera os disparos em andamento até 20 s e interrompe o
 * resto, com o WARNING de contagem e, por disparo, "cancelado no meio"; o interrompido não marca. O stop() do SmartLifecycle é o
 * desligamento. Contexto próprio: depois de parar, o bean não serve a mais ninguém. Leva ~20 s de relógio real.
 */
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class DesligamentoDeLembretesTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	private boolean disparado(long id) {
		return jdbc.sql("SELECT disparado_em FROM lembrete WHERE id = ?").param(id).query().listOfRows().getFirst().get("disparado_em") != null;
	}

	// port: test_v2_encerrar_lembretes_disparo_dentro_do_prazo_e_marcado e test_v2_lifespan_espera_o_disparo_em_andamento_e_marca
	@Test
	void ca08_28_o_disparo_em_andamento_dentro_do_prazo_e_esperado_e_marcado() throws Exception {
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "no prazo", agoraMais(-60));
		var noEnvio = new CountDownLatch(1);
		evo.antesDeResponderSendText((p, id) -> {
			noEnvio.countDown();
			dormir(1500);
		});
		var ciclo = Thread.ofVirtual().start(Propaga.run(lembretes::verificarUmaVez));
		assertThat(noEnvio.await(10, TimeUnit.SECONDS)).isTrue();
		long inicio = System.nanoTime();
		lembretes.stop();
		double segundos = (System.nanoTime() - inicio) / 1e9;
		ciclo.join(10_000);
		assertThat(segundos).as("espera o disparo terminar, sem chegar aos 20 s").isBetween(0.5, 10.0);
		assertThat(disparado(l)).isTrue();
		assertThat(log.tem("WARNING", "disparo(s) de lembrete não terminaram")).isFalse();
		assertThat(log.tem("WARNING", "cancelado no meio")).isFalse();
	}

	// port: test_v2_encerrar_lembretes_disparo_preso_cancelado_nao_marcado_e_logado, test_v1_shutdown_com_lembrete_esperando_o_lock_nao_marca
	@Test
	void ca08_28_o_preso_e_interrompido_aos_20_s_nao_marcado_e_logado_inclusive_o_que_espera_o_lock() throws Exception {
		long c1 = autorizada(CLIENTE);
		long c2 = autorizada(TERCEIRO);
		long esperandoLock = semearLembrete(c1, "espera o lock", agoraMais(-60));
		long esperandoTrava = semearLembrete(c2, "espera a trava", agoraMais(-60));
		var segurando = new CountDownLatch(2);
		var soltar = new CountDownLatch(1);
		var donoDoLock = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(idPrincipal, CLIENTE, () -> {
			segurando.countDown();
			await(soltar);
			return null;
		})));
		// a trava de envio do destino também presa (o lock da conversa C2 está livre; o disparo chega à trava e espera)
		var donoDaTrava = Thread.ofVirtual().start(Propaga.run(() -> travas.comTrava(TERCEIRO, 999, "outro envio", () -> {
			segurando.countDown();
			await(soltar);
			return null;
		})));
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		var ciclo = Thread.ofVirtual().start(Propaga.run(lembretes::verificarUmaVez));
		dormir(800);
		long inicio = System.nanoTime();
		lembretes.stop();
		double segundos = (System.nanoTime() - inicio) / 1e9;
		soltar.countDown();
		donoDoLock.join(10_000);
		donoDaTrava.join(10_000);
		ciclo.join(40_000);

		assertThat(segundos).as("espera o prazo de 20 s e interrompe").isBetween(19.0, 28.0);
		assertThat(disparado(esperandoLock)).isFalse();
		assertThat(disparado(esperandoTrava)).isFalse();
		assertThat(envios()).isEmpty();
		assertThat(log.tem("WARNING", "2 disparo(s) de lembrete não terminaram em 20 s e foram cancelados")).as(log.tudo()).isTrue();
		assertThat(log.tem("WARNING", "Disparo do lembrete " + esperandoLock + " cancelado no meio (desligamento do bot)")).isTrue();
		assertThat(log.tem("WARNING", "Disparo do lembrete " + esperandoTrava + " cancelado no meio (desligamento do bot)")).isTrue();
	}

	private static void await(CountDownLatch l) {
		try {
			l.await(60, TimeUnit.SECONDS);
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
		}
	}
}
