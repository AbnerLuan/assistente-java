package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

/**
 * CA11b.13 (D9, main.py:159-173): o desligamento com um envio em curso de 2 s (dentro do prazo padrao de 20 s) termina o envio,
 * marca na Central e nao comeca o proximo item. Intervalo de 200 ms.
 */
@TestPropertySource(properties = "assistente.central.intervalo-das-voltas=200ms")
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class RotinaDesligamentoNoPrazoTest extends BaseDaRotinaViva {

	// port: test_desligamento_termina_o_envio_em_curso_e_nao_comeca_outro, test_ca34_5_desligamento_com_envio_em_curso_termina_o_envio_e_nao_reenvia
	@Test
	void ca11b_13_o_desligamento_termina_o_envio_em_curso_marca_e_nao_comeca_o_proximo() throws Exception {
		falsa.lembretes.add(item(7, "A", LEMB));
		falsa.lembretes.add(item(8, "B", LEMB));
		falsa.pendentes.add(rev());
		var noEnvio = new CountDownLatch(1);
		evo.antesDeResponderSendText((p, id) -> {
			noEnvio.countDown();
			dormir(2000);
		});
		rotina.start();
		assertThat(noEnvio.await(15, TimeUnit.SECONDS)).isTrue();
		long inicio = System.nanoTime();
		rotina.stop();
		double segundos = (System.nanoTime() - inicio) / 1e9;
		assertThat(segundos).as("espera o envio terminar, sem chegar aos 20 s").isBetween(0.3, 12.0);
		assertThat(textos()).containsExactly("Lembrete: A");
		assertThat(tentativas()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
		assertThat(reserva(8, LEMB_RESERVA)).isNull();
		assertThat(consultasDeRevisao()).as("com parar ligado as revisoes nao comecam").isZero();
		assertThat(log.tem("WARNING", "não terminou em")).isFalse();
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}
}
