package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA08.11 (D9), a trava de envio por destino (locks.py:59-109): uma trava justa por jid do destino, comum a todos os números;
 * enquanto segura, guarda (numero_id, texto) do envio em curso; a entrada sai do mapa quando ninguém segura nem espera.
 */
@Timeout(60)
class TravasDeEnvioTest extends BaseComEvolution {

	private static final String JID = "5500000000010@s.whatsapp.net";

	@Test
	void ca08_11_devolve_o_valor_da_acao_e_o_mapa_volta_a_zero() {
		assertThat(travas.quantas()).isZero();
		String r = travas.comTrava(JID, 7, "texto", () -> "valor");
		assertThat(r).isEqualTo("valor");
		assertThat(travas.quantas()).isZero();
		assertThat(travas.emCurso()).isEmpty();
	}

	@Test
	void ca08_11_enquanto_segura_o_envio_em_curso_e_visivel_com_numero_e_texto() {
		travas.comTrava(JID, 7, "olá 👋", () -> {
			var curso = travas.emCurso();
			assertThat(curso).hasSize(1);
			assertThat(curso.getFirst().jid()).isEqualTo(JID);
			assertThat(curso.getFirst().numeroId()).isEqualTo(7L);
			assertThat(curso.getFirst().texto()).isEqualTo("olá 👋");
			assertThat(travas.quantas()).isEqualTo(1);
			return null;
		});
		assertThat(travas.emCurso()).isEmpty();
	}

	@Test
	void ca08_11_excecao_da_acao_solta_a_trava_e_limpa_o_mapa() {
		assertThatThrownBy(() -> travas.comTrava(JID, 7, "x", () -> {
			throw new IllegalStateException("falha sintética");
		})).isInstanceOf(IllegalStateException.class).hasMessage("falha sintética");
		assertThat(travas.quantas()).isZero();
		assertThat(travas.emCurso()).isEmpty();
		assertThat(travas.comTrava(JID, 7, "y", () -> "de novo")).isEqualTo("de novo");
	}

	@Test
	void ca08_11_dois_numeros_no_mesmo_jid_nunca_seguram_a_trava_ao_mesmo_tempo() throws Exception {
		var dentro = new AtomicInteger();
		var maximo = new AtomicInteger();
		var pool = Executors.newFixedThreadPool(8);
		try {
			var futuros = new ArrayList<Future<?>>();
			for (int i = 0; i < 8; i++) {
				long numero = 1 + (i % 2);
				futuros.add(pool.submit(() -> travas.comTrava(JID, numero, "t" + numero, () -> {
					maximo.accumulateAndGet(dentro.incrementAndGet(), Math::max);
					dormir(30);
					dentro.decrementAndGet();
					return null;
				})));
			}
			for (var f : futuros) {
				f.get(20, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(maximo.get()).isEqualTo(1);
		assertThat(travas.quantas()).isZero();
	}

	@Test
	void ca08_11_jids_diferentes_nao_se_bloqueiam() throws Exception {
		var todosDentro = new CountDownLatch(5);
		var pool = Executors.newFixedThreadPool(5);
		try {
			var futuros = new ArrayList<Future<Boolean>>();
			for (int i = 0; i < 5; i++) {
				String jid = jidN(30 + i);
				futuros.add(pool.submit(() -> travas.comTrava(jid, 1, "t", () -> {
					todosDentro.countDown();
					try {
						// só passa se os 5 estiverem segurando ao mesmo tempo
						return todosDentro.await(10, TimeUnit.SECONDS);
					}
					catch (InterruptedException erro) {
						return false;
					}
				})));
			}
			for (var f : futuros) {
				assertThat(f.get(20, TimeUnit.SECONDS)).isTrue();
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(travas.quantas()).isZero();
	}

	@Test
	void ca08_11_a_trava_e_justa_quem_chegou_primeiro_envia_primeiro() throws Exception {
		var ordem = new CopyOnWriteArrayList<Integer>();
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(6);
		try {
			var primeiro = pool.submit(() -> travas.comTrava(JID, 0, "t0", () -> {
				segurando.countDown();
				try {
					soltar.await(20, TimeUnit.SECONDS);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
				return null;
			}));
			assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
			var esperas = new ArrayList<Future<?>>();
			for (int i = 1; i <= 5; i++) {
				int n = i;
				esperas.add(pool.submit(() -> travas.comTrava(JID, n, "t" + n, () -> ordem.add(n))));
				dormir(150); // cada um entra na fila antes do seguinte
			}
			dormir(200);
			assertThat(ordem).as("enquanto o primeiro segura a trava, ninguém mais entra").isEmpty();
			soltar.countDown();
			primeiro.get(10, TimeUnit.SECONDS);
			for (var f : esperas) {
				f.get(10, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(ordem).containsExactly(1, 2, 3, 4, 5);
	}

	@RepeatedTest(5)
	void ca08_11_muitos_envios_em_muitos_jids_deixam_o_mapa_em_zero() throws Exception {
		var pool = Executors.newFixedThreadPool(32);
		try {
			var futuros = new ArrayList<Future<?>>();
			for (int i = 0; i < 400; i++) {
				String jid = jidN(30 + (i % 20));
				long numero = i % 3;
				futuros.add(pool.submit(() -> travas.comTrava(jid, numero, "t", () -> null)));
			}
			for (var f : futuros) {
				f.get(30, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(travas.quantas()).isZero();
		assertThat(travas.emCurso()).isEmpty();
	}

	@Test
	void ca08_11_dois_numeros_enviando_ao_mesmo_jid_nunca_tem_dois_sendtext_abertos_na_falsa() throws Exception {
		long beta = numeroBeta();
		// a falsa segura cada sendText 200 ms (dentro da janela que ela mede por destino)
		evo.antesDeResponderSendText((pedido, id) -> dormir(200));
		var a = canal(idPrincipal);
		var b = canal(beta);
		var pool = Executors.newFixedThreadPool(6);
		try {
			var futuros = new ArrayList<Future<Envio>>();
			for (int i = 0; i < 3; i++) {
				futuros.add(pool.submit(() -> enviarComTrava(a, idPrincipal, JID, "de A", null)));
				futuros.add(pool.submit(() -> enviarComTrava(b, beta, JID, "de B", null)));
			}
			for (var f : futuros) {
				assertThat(f.get(30, TimeUnit.SECONDS).ok()).isTrue();
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(evo.chamadas("sendtext")).hasSize(6);
		assertThat(evo.maxSimultaneoPara(JID)).as("sendText abertos ao mesmo tempo para o destino").isEqualTo(1);
		assertThat(travas.quantas()).isZero();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca08_11_sem_a_trava_na_falsa_dois_envios_ao_mesmo_jid_se_sobrepoem_o_controle_da_medicao() throws Exception {
		// controle: a falsa mede de verdade (sem a trava de envio, 2 conversas diferentes do MESMO jid de destino coincidem)
		long beta = numeroBeta();
		evo.antesDeResponderSendText((pedido, id) -> dormir(300));
		var a = canal(idPrincipal);
		var b = canal(beta);
		var pool = Executors.newFixedThreadPool(2);
		try {
			List<Future<Envio>> futuros = List.of(
					pool.submit(() -> locks.comLock(idPrincipal, JID, () -> a.enviarTexto(JID, "de A", null))),
					pool.submit(() -> locks.comLock(beta, JID, () -> b.enviarTexto(JID, "de B", null))));
			for (var f : futuros) {
				f.get(30, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(evo.maxSimultaneoPara(JID)).isEqualTo(2);
	}
}
