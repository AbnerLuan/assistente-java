package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA03.10 (PESSOAL), integração: mensagens da mesma conversa são tratadas uma por vez e na ordem de chegada;
 * conversas diferentes (outro jid ou o mesmo jid em outro número) não se bloqueiam; o mapa volta a zero.
 * Fonte: locks.py, roteamento.py:401-424, test_spec02_canal.py (lock e isolamento).
 */
@Timeout(90)
class LockDoWebhookTest extends BaseDaConversa {

	@Test
	void ca03_10_dez_mensagens_da_mesma_conversa_sao_tratadas_uma_por_vez_e_na_ordem_de_chegada() {
		semearConversa(idDoPrincipal, CLIENTE);
		var segura = registro.segurarOPrimeiro();
		var ids = ids("WAORD", 10);
		var mensagens = new ArrayList<Msg>();
		ids.forEach(id -> mensagens.add(msg(CLIENTE, id)));
		// a primeira entra no tratador e segura o lock; as outras 9 chegam e esperam
		postar(mensagens.get(0));
		assertThat(segura.aguardarEntrada()).isTrue();
		postarEmOrdem("teste", idDoPrincipal, mensagens.subList(1, 10), ids.subList(1, 10));
		dormir(300);
		assertThat(registro.ids()).as("só a primeira foi entregue, as 9 esperam o lock").containsExactly("WAORD0");
		assertThat(locks.ocupado(idDoPrincipal, CLIENTE)).isTrue();
		segura.liberar();
		esperarAte(() -> registro.ids().size() == 10, 20);
		assertThat(registro.ids()).containsExactlyElementsOf(ids);
		assertThat(registro.maiorSimultaneidade(idDoPrincipal, CLIENTE)).as("uma por vez").isEqualTo(1);
		// cada início é seguido do próprio fim antes do início seguinte
		var esperado = new ArrayList<String>();
		ids.forEach(id -> {
			esperado.add("ini:" + id);
			esperado.add("fim:" + id);
		});
		assertThat(registro.eventos()).containsExactlyElementsOf(esperado);
		esperarAte(() -> locks.quantos() == 0, 5);
		// port: test_mesma_conversa_em_serie_historico_alternado
	}

	@RepeatedTest(3)
	void ca03_10_vinte_mensagens_simultaneas_da_mesma_conversa_nunca_se_sobrepoem() throws Exception {
		semearConversa(idDoPrincipal, CLIENTE);
		registro.aoTratar(m -> dormir(5));
		var tarefas = new ArrayList<java.util.function.Supplier<Object>>();
		for (int i = 0; i < 20; i++) {
			String id = "WASIM" + i;
			tarefas.add(() -> postar(msg(CLIENTE, id)));
		}
		emParalelo(tarefas);
		esperarAte(() -> registro.ids().size() == 20, 30);
		assertThat(registro.maiorSimultaneidade(idDoPrincipal, CLIENTE)).isEqualTo(1);
		assertThat(registro.ids()).doesNotHaveDuplicates();
		esperarAte(() -> locks.quantos() == 0, 5);
	}

	@Test
	void ca03_10_outra_conversa_anda_enquanto_a_primeira_esta_bloqueada() {
		semearConversa(idDoPrincipal, CLIENTE);
		semearConversa(idDoPrincipal, TERCEIRO);
		var segura = registro.segurar(m -> CLIENTE.equals(m.jid()));
		postar(msg(CLIENTE, "WAA"));
		assertThat(segura.aguardarEntrada()).isTrue();
		postar(msg(TERCEIRO, "WAB"));
		// a segunda conversa termina enquanto a primeira continua segurando o lock
		esperarAte(() -> registro.eventos().contains("fim:WAB"), 10);
		assertThat(locks.ocupado(idDoPrincipal, CLIENTE)).isTrue();
		assertThat(locks.ocupado(idDoPrincipal, TERCEIRO)).isFalse();
		assertThat(registro.eventos()).doesNotContain("fim:WAA");
		segura.liberar();
		esperarAte(() -> registro.eventos().contains("fim:WAA"), 10);
		// port: test_10_conversas_simultaneas_nao_se_bloqueiam
	}

	@Test
	void ca03_10_o_mesmo_jid_em_outro_numero_nao_compartilha_o_lock() {
		long b = numeroB();
		semearConversa(idDoPrincipal, CLIENTE);
		semearConversa(b, CLIENTE);
		var segura = registro.segurar(m -> m.numeroId() == idDoPrincipal);
		postar("teste", msg(CLIENTE, "WAA"));
		assertThat(segura.aguardarEntrada()).isTrue();
		postar("b", msg(CLIENTE, "WAB"));
		esperarAte(() -> registro.eventos().contains("fim:WAB"), 10);
		assertThat(registro.eventos()).doesNotContain("fim:WAA");
		assertThat(locks.ocupado(idDoPrincipal, CLIENTE)).isTrue();
		assertThat(locks.ocupado(b, CLIENTE)).isFalse();
		segura.liberar();
		esperarAte(() -> registro.eventos().contains("fim:WAA"), 10);
		// port: test_mesmo_jid_em_dois_numeros_nao_compartilham_lock
	}

	@Test
	void ca03_10_dez_conversas_simultaneas_nao_se_bloqueiam_e_o_mapa_volta_a_zero() {
		var jids = new ArrayList<String>();
		for (int i = 0; i < 10; i++) {
			String jid = "55119000000" + String.format("%02d", i) + "@s.whatsapp.net";
			jids.add(jid);
			semearConversa(idDoPrincipal, jid);
		}
		// as 10 entram no tratador ao mesmo tempo: o latch só abre quando as 10 estão dentro (em série, travaria)
		var todasDentro = new CountDownLatch(10);
		registro.aoTratar(m -> {
			todasDentro.countDown();
			try {
				if (!todasDentro.await(15, TimeUnit.SECONDS)) {
					throw new IllegalStateException("as conversas se bloquearam: nem todas entraram juntas");
				}
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
		});
		for (String jid : jids) {
			postar(msg(jid));
		}
		esperarAte(() -> registro.eventos().stream().filter(e -> e.startsWith("fim:")).count() == 10, 20);
		assertThat(todasDentro.getCount()).isZero();
		esperarAte(() -> locks.quantos() == 0, 5);
		// port: test_10_conversas_simultaneas_nao_se_bloqueiam
	}

	@Test
	void ca03_10_excecao_no_tratador_nao_vaza_nao_muda_a_resposta_e_solta_o_lock() {
		semearConversa(idDoPrincipal, CLIENTE);
		var chamadas = new AtomicInteger();
		registro.aoTratar(m -> {
			if (chamadas.getAndIncrement() == 0) {
				throw new IllegalStateException("tratador quebrou");
			}
		});
		postar(msg(CLIENTE, "WAEXPLODE")); // postar exige 200 {"ok": true}
		esperarAte(() -> registro.eventos().contains("fim:WAEXPLODE"), 10);
		esperarAte(() -> locks.quantos() == 0 && !locks.ocupado(idDoPrincipal, CLIENTE), 5);
		postar(msg(CLIENTE, "WADENOVO"));
		esperarAte(() -> registro.ids().contains("WADENOVO") && registro.eventos().contains("fim:WADENOVO"), 10);
		assertThat(locks.quantos()).isZero();
		// port: test_webhook_excecao_no_destino_nao_vaza_e_solta_o_lock
	}

	@Test
	void ca03_10_entre_numeros_diferentes_cada_um_tem_a_sua_ordem() {
		long b = numeroB();
		semearConversa(idDoPrincipal, CLIENTE);
		semearConversa(b, CLIENTE);
		var segura = registro.segurar(m -> m.numeroId() == idDoPrincipal && "WAP0".equals(m.waMsgId()));
		postar("teste", msg(CLIENTE, "WAP0"));
		assertThat(segura.aguardarEntrada()).isTrue();
		var ids = List.of("WAP1", "WAP2", "WAP3");
		postarEmOrdem("teste", idDoPrincipal, ids.stream().map(id -> msg(CLIENTE, id)).toList(), ids);
		var idsB = List.of("WAB1", "WAB2", "WAB3");
		postarEmOrdem("b", b, idsB.stream().map(id -> msg(CLIENTE, id)).toList(), idsB);
		esperarAte(() -> registro.eventos().contains("fim:WAB3"), 10);
		assertThat(registro.eventos()).doesNotContain("ini:WAP1");
		segura.liberar();
		esperarAte(() -> registro.eventos().contains("fim:WAP3"), 10);
		var recebidas = registro.ids();
		assertThat(recebidas.stream().filter(i -> i.startsWith("WAB")).toList()).containsExactlyElementsOf(idsB);
		assertThat(recebidas.stream().filter(i -> i.startsWith("WAP")).toList())
				.containsExactly("WAP0", "WAP1", "WAP2", "WAP3");
	}
}
