package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.28 (D14), o ciclo: 50 lembretes de 50 conversas saem num ciclo; com o lock de uma conversa preso, os outros 49 saem e o
 * preso não é disparado de novo pelo ciclo seguinte; vários da mesma conversa saem em ordem e uma vez cada; exceção num
 * disparo ou ao listar não derruba o laço. Fonte: test_concorrencia_lembretes.py e test_spec02_canal.py (test_v1_*).
 */
@Timeout(180)
class LacoDeLembretesTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	private boolean disparado(long id) {
		return jdbc.sql("SELECT disparado_em FROM lembrete WHERE id = ?").param(id).query().listOfRows().getFirst().get("disparado_em") != null;
	}

	// port: test_v1_50_lembretes_de_50_conversas_num_ciclo
	@Test
	void ca08_28_cinquenta_lembretes_de_cinquenta_conversas_saem_num_ciclo() {
		var ids = new ArrayList<Long>();
		for (int i = 0; i < 50; i++) {
			long c = autorizada(jidN(30 + i));
			ids.add(semearLembrete(c, "l" + i, agoraMais(-60)));
		}
		lembretes.verificarUmaVez();
		assertThat(envios()).hasSize(50);
		assertThat(envios().stream().map(BaseDeEnvio.Enviado::text).distinct().count()).isEqualTo(50);
		assertThat(ids).allMatch(this::disparado);
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}

	// port: test_v1_50_lembretes_com_um_lock_preso_os_outros_49_saem + test_v1_lembrete_preso_mais_que_o_timeout_nao_e_redisparado
	@Test
	void ca08_28_com_o_lock_de_uma_conversa_preso_os_outros_49_saem_e_o_preso_nao_e_redisparado() throws Exception {
		var ids = new ArrayList<Long>();
		String presoJid = null;
		long presoId = 0;
		for (int i = 0; i < 50; i++) {
			String jid = jidN(30 + i);
			long c = autorizada(jid);
			long l = semearLembrete(c, "l" + i, agoraMais(-60));
			if (i == 0) {
				presoJid = jid;
				presoId = l;
			}
			else {
				ids.add(l);
			}
		}
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		String presoNoLock = presoJid;
		var dono = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(idPrincipal, presoNoLock, () -> {
			segurando.countDown();
			try {
				soltar.await(60, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		var ciclo1 = Thread.ofVirtual().start(Propaga.run(lembretes::verificarUmaVez));
		try {
			esperarAte(() -> envios().size() == 49, 30);
			// o envio é registrado quando a Evolution falsa recebe; o disparado_em é gravado depois da resposta
			esperarAte(() -> ids.stream().allMatch(this::disparado), 30);
		}
		catch (AssertionError falhou) {
			// o lock não pode ficar preso: o disparo preso vazaria para os testes seguintes
			soltar.countDown();
			throw falhou;
		}
		assertThat(ids).allMatch(this::disparado);
		assertThat(disparado(presoId)).isFalse();
		// o ciclo seguinte não dispara de novo o que ainda espera o lock do ciclo anterior
		var inicio = System.nanoTime();
		lembretes.verificarUmaVez();
		assertThat((System.nanoTime() - inicio) / 1e9).as("sem novos disparos, o ciclo volta logo").isLessThan(5.0);
		assertThat(envios()).hasSize(49);
		soltar.countDown();
		dono.join(10_000);
		ciclo1.join(40_000);
		esperarEnvios(50);
		aquietar();
		assertThat(envios()).as("o preso sai uma vez, depois que o lock é solto").hasSize(50);
		assertThat(disparado(presoId)).isTrue();
	}

	// port: test_v1_tres_lembretes_da_mesma_conversa_em_ordem_e_uma_vez
	@RepeatedTest(5)
	void ca08_28_tres_lembretes_da_mesma_conversa_saem_em_ordem_e_uma_vez_cada() {
		long c = autorizada(CLIENTE);
		semearLembrete(c, "terceiro", agoraMais(-10));
		semearLembrete(c, "primeiro", agoraMais(-30));
		semearLembrete(c, "segundo", agoraMais(-20));
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: primeiro", "⏰ Lembrete: segundo", "⏰ Lembrete: terceiro");
		lembretes.verificarUmaVez();
		assertThat(envios()).hasSize(3);
	}

	// port: test_v1_cinco_lembretes_da_mesma_conversa_com_canal_lento_em_ordem
	@RepeatedTest(5)
	void ca08_28_cinco_lembretes_da_mesma_conversa_com_canal_lento_saem_em_ordem() {
		long c = autorizada(CLIENTE);
		evo.antesDeResponderSendText((p, id) -> dormir(100));
		List<String> esperado = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			semearLembrete(c, "n" + i, agoraMais(-50 + i));
			esperado.add("⏰ Lembrete: n" + i);
		}
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).isEqualTo(esperado);
	}

	// port: test_v1_excecao_numa_tarefa_nao_derruba_o_laco_nem_as_outras
	@Test
	void ca08_28_excecao_num_disparo_nao_derruba_o_laco_nem_os_outros() {
		long c1 = autorizada(CLIENTE);
		long c2 = autorizada(TERCEIRO);
		// No SQLite o disparo lançava por uma data ilegível; em timestamptz ela não existe, então a falha vem de um gatilho: marcar "ruim" como
		// disparado lança (depois de enviar), e o laço e o "bom" seguem
		long ruim = semearLembrete(c1, "ruim", agoraMais(-70));
		PostgresDeTeste.gatilho("falha_marcar_ruim", "BEFORE UPDATE OF disparado_em", "lembrete", "NEW.texto = 'ruim'", "falha sintetica");
		long bom = semearLembrete(c2, "bom", agoraMais(-60));
		assertThatCode(lembretes::verificarUmaVez).doesNotThrowAnyException();
		assertThat(textosEnviados()).containsExactlyInAnyOrder("⏰ Lembrete: ruim", "⏰ Lembrete: bom");
		assertThat(disparado(bom)).isTrue();
		assertThat(disparado(ruim)).isFalse();
		assertThat(log.tem("ERROR", "Falha ao disparar o lembrete " + ruim)).as(log.tudo()).isTrue();
		// o ciclo seguinte roda normalmente
		long novo = semearLembrete(c2, "depois", agoraMais(-5));
		assertThatCode(lembretes::verificarUmaVez).doesNotThrowAnyException();
		assertThat(disparado(novo)).isTrue();
	}

	// port: test_v1_erro_ao_listar_vencidos_nao_derruba_o_laco
	@Test
	void ca08_28_erro_ao_listar_os_vencidos_so_vai_para_o_log() {
		autorizada(CLIENTE);
		PostgresDeTeste.tirarTabela("lembrete");
		assertThatCode(lembretes::verificarUmaVez).doesNotThrowAnyException();
		assertThat(log.tem("ERROR", "Tarefa lembretes: falha no cliente 1")).as(log.tudo()).isTrue();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca08_28_cada_disparo_numa_thread_propria_um_lock_preso_nao_segura_o_ciclo_alem_de_30_s_nem_os_outros() throws Exception {
		long c1 = autorizada(CLIENTE);
		long c2 = autorizada(TERCEIRO);
		semearLembrete(c1, "preso", agoraMais(-60));
		long livre = semearLembrete(c2, "livre", agoraMais(-60));
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var dono = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(idPrincipal, CLIENTE, () -> {
			segurando.countDown();
			try {
				soltar.await(60, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		var ciclo = Thread.ofVirtual().start(Propaga.run(lembretes::verificarUmaVez));
		esperarAte(() -> disparado(livre), 10);
		soltar.countDown();
		dono.join(10_000);
		ciclo.join(40_000);
		assertThat(textosEnviados()).containsExactlyInAnyOrder("⏰ Lembrete: preso", "⏰ Lembrete: livre");
	}
}
