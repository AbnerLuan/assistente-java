package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA08.13 (D7), unitário: FilaDaConversa. Uma fila FIFO por chave (numero_id, jid); uma thread virtual por chave consome um
 * evento por vez; a entrada some do mapa quando a fila esvazia. Interface esperada: {@code new FilaDaConversa()},
 * {@code void enfileirar(long numeroId, String jid, Runnable evento)}, {@code int quantas()}.
 */
@Timeout(60)
class FilaDaConversaTest {

	private static void esperar(java.util.function.BooleanSupplier c) throws Exception {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
		while (!c.getAsBoolean() && System.nanoTime() < limite) {
			Thread.sleep(5);
		}
		assertThat(c.getAsBoolean()).isTrue();
	}

	@RepeatedTest(5)
	void ca08_13_mesma_chave_executa_em_fifo_e_um_de_cada_vez() throws Exception {
		var fila = new FilaDaConversa();
		var ordem = new CopyOnWriteArrayList<Integer>();
		var dentro = new AtomicInteger();
		var maximo = new AtomicInteger();
		for (int i = 0; i < 100; i++) {
			int n = i;
			fila.enfileirar(1, "5500000000010@s.whatsapp.net", () -> {
				maximo.accumulateAndGet(dentro.incrementAndGet(), Math::max);
				ordem.add(n);
				dentro.decrementAndGet();
			});
		}
		esperar(() -> ordem.size() == 100);
		List<Integer> esperado = new ArrayList<>();
		for (int i = 0; i < 100; i++) {
			esperado.add(i);
		}
		assertThat(ordem).isEqualTo(esperado);
		assertThat(maximo.get()).isEqualTo(1);
	}

	@Test
	void ca08_13_a_entrada_some_do_mapa_quando_a_fila_esvazia() throws Exception {
		var fila = new FilaDaConversa();
		var feitos = new AtomicInteger();
		for (int i = 0; i < 20; i++) {
			fila.enfileirar(i % 4, "5500000000010@s.whatsapp.net", feitos::incrementAndGet);
		}
		esperar(() -> feitos.get() == 20);
		esperar(() -> fila.quantas() == 0);
		assertThat(fila.quantas()).isZero();
	}

	@Test
	void ca08_13_chaves_diferentes_andam_em_paralelo() throws Exception {
		var fila = new FilaDaConversa();
		var todosDentro = new CountDownLatch(10);
		var soltar = new CountDownLatch(1);
		for (int i = 0; i < 10; i++) {
			fila.enfileirar(1, "55000000000" + (10 + i) + "@s.whatsapp.net", () -> {
				todosDentro.countDown();
				try {
					soltar.await(20, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
			});
		}
		assertThat(todosDentro.await(10, TimeUnit.SECONDS)).as("10 chaves bloqueadas ao mesmo tempo").isTrue();
		assertThat(fila.quantas()).isEqualTo(10);
		soltar.countDown();
		esperar(() -> fila.quantas() == 0);
	}

	@Test
	void ca08_13_o_mesmo_jid_em_dois_numeros_nao_compartilha_fila() throws Exception {
		var fila = new FilaDaConversa();
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var segundoRodou = new CountDownLatch(1);
		fila.enfileirar(1, "5500000000010@s.whatsapp.net", () -> {
			segurando.countDown();
			try {
				soltar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
		});
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		fila.enfileirar(2, "5500000000010@s.whatsapp.net", segundoRodou::countDown);
		assertThat(segundoRodou.await(5, TimeUnit.SECONDS)).isTrue();
		soltar.countDown();
		esperar(() -> fila.quantas() == 0);
	}

	@Test
	void ca08_13_excecao_num_evento_nao_para_a_fila_dos_seguintes() throws Exception {
		var fila = new FilaDaConversa();
		var feitos = Collections.synchronizedList(new ArrayList<String>());
		fila.enfileirar(1, "5500000000010@s.whatsapp.net", () -> feitos.add("a"));
		fila.enfileirar(1, "5500000000010@s.whatsapp.net", () -> {
			throw new IllegalStateException("falha sintética");
		});
		fila.enfileirar(1, "5500000000010@s.whatsapp.net", () -> feitos.add("c"));
		esperar(() -> feitos.size() == 2);
		assertThat(feitos).containsExactly("a", "c");
		esperar(() -> fila.quantas() == 0);
	}

	@Test
	void ca08_13_depois_de_esvaziar_a_mesma_chave_volta_a_funcionar() throws Exception {
		var fila = new FilaDaConversa();
		var feitos = new AtomicInteger();
		fila.enfileirar(1, "5500000000010@s.whatsapp.net", feitos::incrementAndGet);
		esperar(() -> feitos.get() == 1 && fila.quantas() == 0);
		fila.enfileirar(1, "5500000000010@s.whatsapp.net", feitos::incrementAndGet);
		esperar(() -> feitos.get() == 2 && fila.quantas() == 0);
	}
}
