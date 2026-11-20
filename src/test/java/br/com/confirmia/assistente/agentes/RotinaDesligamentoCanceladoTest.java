package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

/**
 * CA11b.13 (D9, central.py:1306-1326): com prazo de 1 s e envio de 5 s, a volta e interrompida, o WARNING
 * {@code A volta dos lembretes da Central não terminou em 1 s e foi cancelada} sai, nada e marcado, a reserva fica (a interrupcao
 * NAO e FALHOU, D5) e a volta seguinte nao reenvia: ate 300 s e OCUPADO, depois so marca.
 */
@TestPropertySource(properties = { "assistente.central.intervalo-das-voltas=200ms", "assistente.central.prazo-no-desligamento=1s" })
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class RotinaDesligamentoCanceladoTest extends BaseDaRotinaViva {

	// port: test_desligamento_com_prazo_curto_cancela_e_nao_reenvia
	@Test
	void ca11b_13_prazo_de_1_s_e_envio_de_5_s_cancela_avisa_nao_marca_e_nao_reenvia() throws Exception {
		falsa.lembretes.add(item());
		var noEnvio = new CountDownLatch(1);
		evo.antesDeResponderSendText((p, id) -> {
			noEnvio.countDown();
			dormir(5000);
		});
		rotina.start();
		assertThat(noEnvio.await(15, TimeUnit.SECONDS)).isTrue();
		long inicio = System.nanoTime();
		rotina.stop();
		double segundos = (System.nanoTime() - inicio) / 1e9;
		assertThat(segundos).as("espera o prazo de 1 s e interrompe, sem esperar os 5 s").isBetween(0.8, 4.5);
		assertThat(log.linhas().stream().anyMatch(l -> l.matches(
				"(?s)WARNING A volta dos lembretes da Central não terminou em \\d+(\\.\\d+)? s e foi cancelada.*"))).as(String.join("\n", log.linhas()))
			.isTrue();
		assertThat(falsa.marcados).isEmpty();
		assertThat(marcacoesDeLembrete()).isZero();
		var r = reserva();
		assertThat(r).as("a interrupcao nao libera a reserva (nao e FALHOU)").isNotNull();
		assertThat(r.get("enviado_em")).isNull();
		assertThat(r.get("marcado_em")).isNull();
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		// proxima subida (volta direto): nao reenvia; depois de 300 s so marca
		evo.antesDeResponderSendText(null);
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(marcacoesDeLembrete()).isZero();
		relogio.avancar(Duration.ofSeconds(305));
		assertThat(volta()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(avisos("Lembrete da pendência 7 reservado sem desfecho: marco na Central sem reenviar")).isEqualTo(1);
	}
}
