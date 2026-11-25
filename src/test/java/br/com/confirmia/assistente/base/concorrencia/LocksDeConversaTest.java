package br.com.confirmia.assistente.base.concorrencia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA03.10, unitário do {@link LocksDeConversa} (spec 03, D3): justo (FIFO), não reentrante, o mapa volta a zero e, com
 * espera máxima, {@link ConversaOcupada} no prazo sem deixar a vaga presa. Fonte: locks.py:1-58 e
 * test_lock_limpa_dicionario_mesmo_com_excecao. Cada teste usa a sua instância (sem estado compartilhado) e todo
 * teste tem prazo: um deadlock não trava a suíte.
 */
@Timeout(30)
class LocksDeConversaTest {

	private final LocksDeConversa locks = new LocksDeConversa();
	private final List<ExecutorService> pools = new ArrayList<>();

	@AfterEach
	void encerrar() {
		pools.forEach(ExecutorService::shutdownNow);
	}

	private ExecutorService pool() {
		var p = Executors.newCachedThreadPool(r -> {
			var t = new Thread(Propaga.run(r));
			t.setDaemon(true); // uma thread presa (não reentrância) não segura a JVM
			return t;
		});
		pools.add(p);
		return p;
	}

	private static void esperarAte(BooleanSupplier condicao) {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < limite) {
			if (condicao.getAsBoolean()) {
				return;
			}
			dormir(5);
		}
		assertThat(condicao.getAsBoolean()).as("condição não atingida em 10 s").isTrue();
	}

	private static void dormir(long ms) {
		try {
			Thread.sleep(ms);
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(erro);
		}
	}

	/** Pega o lock numa thread e o segura até {@code soltar}; devolve o futuro, depois de a thread já estar dentro. */
	private Future<?> segurar(long numero, String jid, CountDownLatch soltar) throws Exception {
		var dentro = new CountDownLatch(1);
		Future<?> f = pool().submit(Propaga.call(() -> locks.comLock(numero, jid, () -> {
			dentro.countDown();
			try {
				soltar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		assertThat(dentro.await(5, TimeUnit.SECONDS)).as("o segurador entrou").isTrue();
		return f;
	}

	@Test
	void ca03_10_comLock_devolve_o_valor_da_acao_e_o_mapa_fica_vazio() {
		assertThat(locks.quantos()).isZero();
		String r = locks.comLock(1, "a", () -> {
			assertThat(locks.ocupado(1, "a")).isTrue();
			assertThat(locks.quantos()).isEqualTo(1);
			return "ok";
		});
		assertThat(r).isEqualTo("ok");
		assertThat(locks.ocupado(1, "a")).isFalse();
		assertThat(locks.quantos()).isZero();
		assertThat(locks.<Object>comLock(1, "a", () -> null)).isNull();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_ocupado_distingue_numero_e_jid() throws Exception {
		var soltar = new CountDownLatch(1);
		var f = segurar(1, "a", soltar);
		assertThat(locks.ocupado(1, "a")).isTrue();
		assertThat(locks.ocupado(2, "a")).isFalse();
		assertThat(locks.ocupado(1, "b")).isFalse();
		assertThat(locks.ocupado(1, "A")).isFalse();
		assertThat(locks.quantos()).isEqualTo(1);
		soltar.countDown();
		f.get(5, TimeUnit.SECONDS);
		assertThat(locks.ocupado(1, "a")).isFalse();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_chaves_diferentes_nao_se_bloqueiam() throws Exception {
		var soltar = new CountDownLatch(1);
		var f = segurar(1, "a", soltar);
		// outro jid e o mesmo jid em outro número passam na hora, com prazo curto: se bloqueassem, daria ConversaOcupada
		assertThat(locks.comLock(1, "b", Duration.ofMillis(300), () -> "b")).isEqualTo("b");
		assertThat(locks.comLock(2, "a", Duration.ofMillis(300), () -> "n2")).isEqualTo("n2");
		soltar.countDown();
		f.get(5, TimeUnit.SECONDS);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_o_lock_e_justo_fifo_com_n_threads() throws Exception {
		int n = 12;
		var soltar = new CountDownLatch(1);
		var segurador = segurar(1, "a", soltar);
		var ordem = Collections.synchronizedList(new ArrayList<Integer>());
		var threads = new ArrayList<Thread>();
		for (int i = 0; i < n; i++) {
			int idx = i;
			var t = new Thread(Propaga.run(() -> locks.comLock(1, "a", () -> ordem.add(idx))), "espera-" + i);
			t.setDaemon(true);
			threads.add(t);
			t.start();
			// cada uma entra na fila antes da próxima começar: o estado da thread dá a prova de que está esperando
			esperarAte(() -> t.getState() == Thread.State.WAITING || t.getState() == Thread.State.TIMED_WAITING
					|| t.getState() == Thread.State.BLOCKED);
			dormir(20);
		}
		assertThat(ordem).isEmpty();
		soltar.countDown();
		segurador.get(5, TimeUnit.SECONDS);
		for (var t : threads) {
			t.join(10_000);
		}
		var esperada = new ArrayList<Integer>();
		for (int i = 0; i < n; i++) {
			esperada.add(i);
		}
		assertThat(ordem).containsExactlyElementsOf(esperada);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_exclusao_mutua_com_50_threads_sem_perder_incremento() throws Exception {
		int n = 50;
		var contador = new int[1]; // deliberadamente não atômico: só o lock o protege
		var dentro = new AtomicInteger();
		var maior = new AtomicInteger();
		var pronto = new CountDownLatch(n);
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<?>>();
		var p = pool();
		for (int i = 0; i < n; i++) {
			futuros.add(p.submit(Propaga.call(() -> {
				pronto.countDown();
				largada.await();
				return locks.comLock(7, "x", () -> {
					maior.accumulateAndGet(dentro.incrementAndGet(), Math::max);
					int v = contador[0];
					Thread.yield();
					contador[0] = v + 1;
					dentro.decrementAndGet();
					return null;
				});
			})));
		}
		assertThat(pronto.await(10, TimeUnit.SECONDS)).isTrue();
		largada.countDown();
		for (var f : futuros) {
			f.get(20, TimeUnit.SECONDS);
		}
		assertThat(contador[0]).isEqualTo(n);
		assertThat(maior.get()).isEqualTo(1);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_nao_e_reentrante_a_mesma_thread_pegando_de_novo_com_prazo_da_conversa_ocupada() {
		var interno = new AtomicBoolean();
		assertThatThrownBy(() -> locks.comLock(1, "a", () -> locks.comLock(1, "a", Duration.ofMillis(200), () -> {
			interno.set(true);
			return null;
		}))).isInstanceOf(ConversaOcupada.class);
		assertThat(interno).as("a ação interna não pode rodar").isFalse();
		assertThat(locks.ocupado(1, "a")).isFalse();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_nao_e_reentrante_sem_prazo_a_mesma_thread_bloqueia() throws Exception {
		var dentro = new CountDownLatch(1);
		var interno = new AtomicBoolean();
		var pool = pool();
		Future<?> f = pool.submit(Propaga.call(() -> locks.comLock(1, "a", () -> {
			dentro.countDown();
			return locks.comLock(1, "a", () -> {
				interno.set(true);
				return null;
			});
		})));
		assertThat(dentro.await(5, TimeUnit.SECONDS)).isTrue();
		// reentrante terminaria na hora; não reentrante fica esperando a si mesma
		assertThatThrownBy(() -> f.get(700, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
		assertThat(interno).isFalse();
		assertThat(locks.ocupado(1, "a")).isTrue();
		f.cancel(true);
		pool.shutdownNow();
	}

	@Test
	void ca03_10_excecao_dentro_da_acao_solta_o_lock_e_propaga() {
		var erro = new IllegalStateException("destino quebrou");
		assertThatThrownBy(() -> locks.comLock(1, "a", () -> {
			assertThat(locks.ocupado(1, "a")).isTrue();
			throw erro;
		})).isSameAs(erro);
		assertThat(locks.ocupado(1, "a")).isFalse();
		assertThat(locks.quantos()).isZero();
		// e o próximo pega na hora
		assertThat(locks.comLock(1, "a", Duration.ofMillis(200), () -> "de novo")).isEqualTo("de novo");
		// port: test_lock_limpa_dicionario_mesmo_com_excecao
	}

	@Test
	void ca03_10_excecao_de_erro_error_tambem_solta_o_lock() {
		assertThatThrownBy(() -> locks.comLock(1, "a", () -> {
			throw new AssertionError("fatal");
		})).isInstanceOf(AssertionError.class);
		assertThat(locks.ocupado(1, "a")).isFalse();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_com_espera_a_conversa_ocupada_sai_no_prazo_sem_deixar_vaga_presa() throws Exception {
		var soltar = new CountDownLatch(1);
		var f = segurar(1, "a", soltar);
		long ini = System.nanoTime();
		assertThatThrownBy(() -> locks.comLock(1, "a", Duration.ofMillis(300), () -> "nunca"))
				.isInstanceOf(ConversaOcupada.class);
		long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - ini);
		assertThat(ms).as("desistiu no prazo, nem antes nem muito depois").isBetween(250L, 2000L);
		// o dono continua dono e a desistência não deixou rastro
		assertThat(locks.ocupado(1, "a")).isTrue();
		assertThat(locks.quantos()).isEqualTo(1);
		soltar.countDown();
		f.get(5, TimeUnit.SECONDS);
		assertThat(locks.ocupado(1, "a")).isFalse();
		assertThat(locks.quantos()).isZero();
		// a vaga não ficou presa: pega na hora
		assertThat(locks.comLock(1, "a", Duration.ofMillis(200), () -> "livre")).isEqualTo("livre");
	}

	@Test
	void ca03_10_quem_desistiu_no_prazo_nao_atrapalha_a_fila_de_quem_esta_atras() throws Exception {
		var soltar = new CountDownLatch(1);
		var segurador = segurar(1, "a", soltar);
		var pool = pool();
		var ordem = Collections.synchronizedList(new ArrayList<String>());
		// A espera sem prazo (fica na frente), B tem prazo curto e desiste, C espera sem prazo (atrás)
		Future<?> a = pool.submit(Propaga.call(() -> locks.comLock(1, "a", () -> ordem.add("A"))));
		dormir(100);
		Future<?> b = pool.submit(Propaga.call(() -> {
			try {
				return locks.comLock(1, "a", Duration.ofMillis(200), () -> ordem.add("B"));
			}
			catch (ConversaOcupada erro) {
				return ordem.add("B-desistiu");
			}
		}));
		dormir(50);
		Future<?> c = pool.submit(Propaga.call(() -> locks.comLock(1, "a", () -> ordem.add("C"))));
		b.get(5, TimeUnit.SECONDS);
		assertThat(ordem).containsExactly("B-desistiu");
		soltar.countDown();
		segurador.get(5, TimeUnit.SECONDS);
		a.get(5, TimeUnit.SECONDS);
		c.get(5, TimeUnit.SECONDS);
		assertThat(ordem).containsExactly("B-desistiu", "A", "C");
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_prazo_zero_com_o_lock_livre_pega_e_com_o_lock_ocupado_desiste_na_hora() throws Exception {
		assertThat(locks.comLock(1, "a", Duration.ZERO, () -> "livre")).isEqualTo("livre");
		var soltar = new CountDownLatch(1);
		var f = segurar(1, "a", soltar);
		long ini = System.nanoTime();
		assertThatThrownBy(() -> locks.comLock(1, "a", Duration.ZERO, () -> "nunca")).isInstanceOf(ConversaOcupada.class);
		assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - ini)).isLessThan(1000);
		soltar.countDown();
		f.get(5, TimeUnit.SECONDS);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_com_espera_e_o_lock_livre_na_metade_do_prazo_pega() throws Exception {
		var soltar = new CountDownLatch(1);
		var f = segurar(1, "a", soltar);
		var pool = pool();
		Future<String> espera = pool.submit(Propaga.call(() -> locks.comLock(1, "a", Duration.ofSeconds(10), () -> "peguei")));
		dormir(200);
		soltar.countDown();
		assertThat(espera.get(5, TimeUnit.SECONDS)).isEqualTo("peguei");
		f.get(5, TimeUnit.SECONDS);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_cem_desistencias_seguidas_nao_vazam_vaga() throws Exception {
		var soltar = new CountDownLatch(1);
		var f = segurar(1, "a", soltar);
		for (int i = 0; i < 100; i++) {
			assertThatThrownBy(() -> locks.comLock(1, "a", Duration.ofMillis(5), () -> "nunca"))
					.isInstanceOf(ConversaOcupada.class);
		}
		assertThat(locks.quantos()).isEqualTo(1);
		soltar.countDown();
		f.get(5, TimeUnit.SECONDS);
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_quantos_volta_a_zero_depois_de_muitas_chaves_e_threads() throws Exception {
		var p = pool();
		var futuros = new ArrayList<Future<?>>();
		for (int i = 0; i < 200; i++) {
			int k = i;
			futuros.add(p.submit(Propaga.call(() -> locks.comLock(k % 5, "j" + (k % 7), () -> {
				if (k % 11 == 0) {
					throw new IllegalStateException("falha " + k);
				}
				return k;
			}))));
		}
		for (var f : futuros) {
			try {
				f.get(20, TimeUnit.SECONDS);
			}
			catch (java.util.concurrent.ExecutionException esperado) {
				assertThat(esperado.getCause()).isInstanceOf(IllegalStateException.class);
			}
		}
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_thread_interrompida_na_fila_nao_prende_a_vaga_nem_as_outras() throws Exception {
		// port: test_lock_limpa_dicionario_mesmo_com_excecao (a tarefa 3 cancelada na fila)
		var soltar = new CountDownLatch(1);
		var segurador = segurar(1, "a", soltar);
		int n = 20;
		var executadas = new AtomicInteger();
		var threads = new ArrayList<Thread>();
		for (int i = 0; i < n; i++) {
			var t = new Thread(Propaga.run(() -> {
				try {
					locks.comLock(1, "a", () -> executadas.incrementAndGet());
				}
				catch (RuntimeException interrompida) {
					// aceitável: a interrupção pode virar exceção; o que importa é não prender a vaga
				}
			}));
			t.setDaemon(true);
			threads.add(t);
			t.start();
		}
		dormir(200);
		threads.get(3).interrupt();
		soltar.countDown();
		segurador.get(5, TimeUnit.SECONDS);
		for (var t : threads) {
			t.join(10_000);
			assertThat(t.isAlive()).as("nenhuma thread ficou presa no lock").isFalse();
		}
		assertThat(executadas.get()).isGreaterThanOrEqualTo(n - 1);
		assertThat(locks.ocupado(1, "a")).isFalse();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca03_10_jid_com_unicode_ou_vazio_e_chave_valida_e_numero_negativo_ou_enorme_tambem() {
		assertThat(locks.comLock(0, "", () -> 1)).isEqualTo(1);
		assertThat(locks.comLock(-1, "\u00e9\uD83D\uDE80@s.whatsapp.net", () -> 2)).isEqualTo(2);
		assertThat(locks.comLock(Long.MAX_VALUE, "x".repeat(100_000), () -> 3)).isEqualTo(3);
		assertThat(locks.quantos()).isZero();
	}
}
