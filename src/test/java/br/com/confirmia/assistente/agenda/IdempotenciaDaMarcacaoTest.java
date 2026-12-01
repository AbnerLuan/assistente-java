package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** CAG1.14: o mesmo marcar com a mesma (conversa_id, wa_msg_id), em sequência ou simultâneo, dá um compromisso, uma ocupação e um evento, e as chamadas devolvem o mesmo compromisso. */
@Timeout(120)
class IdempotenciaDaMarcacaoTest {

	@Test
	void cag1_14_em_sequencia() {
		var t = AgendaDeTeste.nova();
		t.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		var pedido = t.com(t.pedidoDaIa(terca("15:00")), null, false, false, "wa-1", 1L);
		var primeiro = t.operacoes.marcar(pedido);
		var segundo = t.operacoes.marcar(pedido);
		assertThat(segundo.id()).isEqualTo(primeiro.id());
		assertThat(t.contar("agenda_compromisso")).isEqualTo(1);
		assertThat(t.contar("agenda_ocupacao")).isEqualTo(1);
		assertThat(t.contar("agenda_evento")).isEqualTo(1);
		// outra mensagem da mesma conversa é outro compromisso (outro horário)
		assertThat(t.operacoes.marcar(t.com(t.pedidoDaIa(terca("16:00")), null, false, false, "wa-2", 1L)).id()).isNotEqualTo(primeiro.id());
	}

	@Test
	void cag1_14_com_dez_threads() throws Exception {
		var t = AgendaDeTeste.nova();
		t.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		var pedido = t.com(t.pedidoDaIa(terca("15:00")), null, false, false, "wa-simultanea", 1L);
		var partida = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(10);
		try {
			var futuros = new ArrayList<java.util.concurrent.Future<Compromisso>>();
			for (int i = 0; i < 10; i++) {
				futuros.add(pool.submit(() -> {
					partida.await();
					return t.operacoes.marcar(pedido);
				}));
			}
			partida.countDown();
			var ids = new ArrayList<Long>();
			for (var f : futuros) {
				ids.add(f.get(90, TimeUnit.SECONDS).id());
			}
			assertThat(ids).hasSize(10).containsOnly(ids.get(0));
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(t.contar("agenda_compromisso")).isEqualTo(1);
		assertThat(t.contar("agenda_ocupacao")).isEqualTo(1);
		assertThat(t.contar("agenda_evento")).isEqualTo(1);
	}
}
