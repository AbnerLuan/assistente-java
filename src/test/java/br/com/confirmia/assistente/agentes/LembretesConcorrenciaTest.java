package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA11b.8 (D5, D6, garantias 7 e 9) com threads reais: duas ou mais voltas dos lembretes ao mesmo tempo nunca enviam o mesmo
 * lembrete duas vezes, nunca marcam na Central um envio em andamento ou que nao saiu, e nunca deixam lock ou trava presos.
 */
@Timeout(300)
class LembretesConcorrenciaTest extends BaseDaRotina {

	private static int indiceDe(List<String> ordem, String... qualquerUm) {
		for (int i = 0; i < ordem.size(); i++) {
			for (String q : qualquerUm) {
				if (ordem.get(i).equals(q)) {
					return i;
				}
			}
		}
		return -1;
	}

	// port: test_duas_voltas_concorrentes_nunca_marcam_envio_em_andamento
	@ParameterizedTest
	@ValueSource(strings = { "400", "ok", "500" })
	void ca11b_8_duas_voltas_concorrentes_nunca_marcam_envio_em_andamento_nem_enviam_duas_vezes(String primeiro) throws Exception {
		falsa.lembretes.add(item());
		resultadosDeEnvio(primeiro + "@200");
		var largada = new CountDownLatch(1);
		var voltas = new ArrayList<Thread>();
		for (int i = 0; i < 2; i++) {
			voltas.add(Thread.ofVirtual().start(() -> {
				try {
					largada.await();
				}
				catch (InterruptedException e) {
					return;
				}
				volta();
			}));
		}
		largada.countDown();
		for (Thread t : voltas) {
			t.join(30_000);
		}
		var ordem = new ArrayList<>(falsa.ordem);
		// nenhuma marcacao antes de um envio que saiu (ok) ou que pode ter saido (500)
		int marcou = indiceDe(ordem, "marcar:7");
		int saiu = indiceDe(ordem, "envio:ok", "envio:500");
		if (marcou >= 0) {
			assertThat(saiu).as("marcou sem envio que saiu: " + ordem).isGreaterThanOrEqualTo(0).isLessThan(marcou);
		}
		if (primeiro.equals("400")) {
			// nao saiu: ninguem marca ate sair; ou a segunda volta reenviou, ou a proxima reenvia
			if (mensagensEnviadas() == 0) {
				assertThat(marcacoesDeLembrete()).isZero();
				assertThat(reserva()).isNull();
				assertThat(volta()).isEqualTo(1);
			}
			assertThat(mensagensEnviadas()).isEqualTo(1);
			assertThat(falsa.marcados).containsExactly(7L);
		}
		else {
			assertThat(tentativas()).as(ordem.toString()).isEqualTo(1);
			assertThat(falsa.marcados).containsExactly(7L);
		}
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}

	// port: test_volta_concorrente_com_reserva_em_andamento_pula_sem_marcar
	@Test
	void ca11b_8_volta_com_reserva_em_andamento_noutra_volta_pula_sem_marcar_nem_esperar() throws Exception {
		falsa.lembretes.add(item());
		resultadosDeEnvio("400@600");
		var primeira = Thread.ofVirtual().start(() -> volta());
		aguardar(() -> falsa.ordem.contains("envio:400"), 15);
		// a primeira esta no meio do envio: a segunda nao pode marcar nem reenviar
		long inicio = System.nanoTime();
		assertThat(volta()).isZero();
		assertThat((System.nanoTime() - inicio) / 1e9).as("OCUPADO nao espera o lock").isLessThan(0.5);
		assertThat(marcacoesDeLembrete()).isZero();
		assertThat(tentativas()).isEqualTo(1);
		primeira.join(20_000);
		// o envio falhou (400): a reserva sumiu e a proxima volta envia
		assertThat(reserva()).isNull();
		assertThat(volta()).isEqualTo(1);
		assertThat(falsa.marcados).containsExactly(7L);
	}

	// port: test_muitas_voltas_concorrentes_um_envio_por_lembrete
	@Test
	void ca11b_8_oito_voltas_concorrentes_enviam_um_so_por_lembrete() throws Exception {
		for (int i = 1; i <= 5; i++) {
			falsa.lembretes.add(item(i, "T" + i, "2026-10-18T1" + i + ":00:00Z"));
		}
		resultadosDeEnvio("ok@20", "ok@20", "ok@20", "ok@20", "ok@20", "ok@20", "ok@20", "ok@20");
		var largada = new CountDownLatch(1);
		var voltas = new ArrayList<Thread>();
		var total = new AtomicInteger();
		for (int i = 0; i < 8; i++) {
			voltas.add(Thread.ofVirtual().start(() -> {
				try {
					largada.await();
				}
				catch (InterruptedException e) {
					return;
				}
				total.addAndGet(volta());
			}));
		}
		largada.countDown();
		for (Thread t : voltas) {
			t.join(60_000);
		}
		assertThat(textos()).containsExactlyInAnyOrder("Lembrete: T1", "Lembrete: T2", "Lembrete: T3", "Lembrete: T4", "Lembrete: T5");
		assertThat(total.get()).isEqualTo(5);
		assertThat(falsa.marcados).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L);
		assertThat(mensagensEnviadas()).isEqualTo(5);
		assertThat(reservas()).isEqualTo(5);
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
		assertThat(evo.maxSimultaneoPara(DONO)).as("nunca dois sendText ao mesmo tempo para o dono").isEqualTo(1);
	}

	// o limite de 10 por hora vale mesmo com voltas simultaneas: a contagem e feita antes do lock, mas a reserva e unica
	@Test
	void ca11b_9_voltas_concorrentes_nunca_enviam_o_mesmo_item_duas_vezes_mesmo_no_limite() throws Exception {
		for (int i = 1; i <= 12; i++) {
			falsa.lembretes.add(item(i, "T" + i, String.format("2026-10-18T10:%02d:00Z", i)));
		}
		var voltas = new ArrayList<Thread>();
		var largada = new CountDownLatch(1);
		for (int i = 0; i < 4; i++) {
			voltas.add(Thread.ofVirtual().start(() -> {
				try {
					largada.await();
				}
				catch (InterruptedException e) {
					return;
				}
				volta();
			}));
		}
		largada.countDown();
		for (Thread t : voltas) {
			t.join(60_000);
		}
		var distintos = textos().stream().distinct().count();
		assertThat((long) textos().size()).as("nenhum texto repetido").isEqualTo(distintos);
		assertThat(textos().size()).isBetween(10, 12);
		assertThat(locks.quantos()).isZero();
	}
}
