package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.h;
import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** QA da AG1: corridas entre remarcar, cancelar, aprovar e expirar. Todo desfecho precisa ser sucesso ou {@link ErroDaAgenda}: exceção de SQL crua é defeito. */
@Timeout(240)
class QaConcorrenciaDaAgendaTest {

	/** O resultado de cada tarefa: o valor, ou o erro (de domínio ou não). */
	private record Saida(Object valor, Throwable erro) {

		String codigo() {
			return erro instanceof ErroDaAgenda e ? e.codigo() : erro == null ? "ok" : erro.getClass().getSimpleName() + ": " + erro.getMessage();
		}
	}

	private static List<Saida> disparar(List<Callable<?>> tarefas) throws Exception {
		var partida = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(tarefas.size());
		try {
			var futuros = new ArrayList<Future<Saida>>();
			for (var tarefa : tarefas) {
				futuros.add(pool.submit(() -> {
					partida.await();
					try {
						return new Saida(tarefa.call(), null);
					}
					catch (Throwable erro) {
						return new Saida(null, erro);
					}
				}));
			}
			partida.countDown();
			var saidas = new ArrayList<Saida>();
			for (var f : futuros) {
				saidas.add(f.get(120, TimeUnit.SECONDS));
			}
			return saidas;
		}
		finally {
			pool.shutdownNow();
		}
	}

	private static void soDominio(List<Saida> saidas, String contexto) {
		assertThat(saidas).as(contexto).allSatisfy(s -> assertThat(s.erro() == null || s.erro() instanceof ErroDaAgenda).as(s.codigo()).isTrue());
	}

	@Test
	void QA_remarcar_e_cancelar_o_mesmo_compromisso_em_paralelo_termina_cancelado_sem_ocupacao_e_sem_excecao_crua() throws Exception {
		var t = AgendaDeTeste.nova();
		for (int rodada = 0; rodada < 20; rodada++) {
			var c = t.operacoes.marcar(t.pedidoDoPainel(h("2026-10-20T09:00").plus(Duration.ofDays(rodada))));
			var novo = c.inicio().plus(Duration.ofHours(3));
			var saidas = disparar(
					List.of(() -> t.operacoes.remarcar(c.id(), novo, null, Autor.painel(7)), () -> t.operacoes.cancelar(c.id(), Autor.painel(8))));
			soDominio(saidas, "rodada " + rodada);
			assertThat(saidas.get(1).codigo()).as("cancelar sempre vence ou empata").isEqualTo("ok");
			assertThat(t.repositorio.compromisso(c.id(), false).orElseThrow().situacao()).isEqualTo(Situacao.CANCELADO);
			assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + c.id())).as("sem ocupação órfã na rodada " + rodada)
					.isZero();
			assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + c.id() + " AND tipo = 'cancelado'")).isEqualTo(1);
		}
	}

	@Test
	void QA_aprovar_e_expirar_o_mesmo_pendente_vencido_em_paralelo_deixa_um_desfecho_coerente() throws Exception {
		var t = AgendaDeTeste.nova();
		var base = t.relogio.instant();
		for (int rodada = 0; rodada < 20; rodada++) {
			t.relogio.definir(base);
			var c = t.operacoes.marcar(t.com(t.pedidoDoPainel(h("2026-10-20T09:00").plus(Duration.ofDays(rodada))), null, false, true, null, null));
			t.relogio.definir(base.plus(Duration.ofHours(13)));
			var saidas = disparar(
					List.of(() -> t.operacoes.aprovar(c.id(), Autor.painel(7)), () -> t.operacoes.expirarVencidos(), () -> t.operacoes.expirarVencidos()));
			soDominio(saidas, "rodada " + rodada);
			var depois = t.repositorio.compromisso(c.id(), false).orElseThrow();
			long ocup = t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + c.id());
			long expirado = t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + c.id() + " AND tipo = 'expirado'");
			long aprovado = t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + c.id() + " AND tipo = 'aprovado'");
			if (depois.situacao() == Situacao.MARCADO) {
				assertThat(saidas.get(0).codigo()).isEqualTo("ok");
				assertThat(new long[]{ocup, expirado, aprovado}).as("aprovado: ocupação mantida, sem expiração").containsExactly(1, 0, 1);
			}
			else {
				assertThat(depois.situacao()).isEqualTo(Situacao.CANCELADO);
				assertThat(saidas.get(0).codigo()).isEqualTo("transicao_invalida");
				assertThat(new long[]{ocup, expirado, aprovado}).as("expirado: sem ocupação, um só evento").containsExactly(0, 1, 0);
			}
			assertThat(saidas.get(1).erro()).isNull();
		}
	}

	@Test
	void QA_dois_remarcares_trocando_os_horarios_em_paralelo_nao_vazam_impasse_do_banco() throws Exception {
		var t = AgendaDeTeste.nova();
		for (int rodada = 0; rodada < 4; rodada++) {
			var dia = h("2026-10-20T09:00").plus(Duration.ofDays(rodada));
			var a = t.operacoes.marcar(t.pedidoDoPainel(dia));
			var b = t.operacoes.marcar(t.pedidoDoPainel(dia.plus(Duration.ofHours(1))));
			var saidas = disparar(List.of(() -> t.operacoes.remarcar(a.id(), b.inicio(), null, Autor.painel(7)),
					() -> t.operacoes.remarcar(b.id(), a.inicio(), null, Autor.painel(8))));
			soDominio(saidas, "troca na rodada " + rodada);
			assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id IN (" + a.id() + "," + b.id() + ")")).isEqualTo(2);
		}
	}

	@Test
	void QA_dez_marcacoes_do_mesmo_horario_enquanto_o_ocupante_cancela_nunca_gravam_duas() throws Exception {
		var t = AgendaDeTeste.nova();
		var ocupante = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var tarefas = new ArrayList<Callable<?>>();
		tarefas.add(() -> t.operacoes.cancelar(ocupante.id(), Autor.painel(7)));
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> t.operacoes.marcar(t.pedidoDoPainel(terca("15:00"))));
		}
		var saidas = disparar(tarefas);
		soDominio(saidas, "marcar x cancelar");
		assertThat(saidas.subList(1, saidas.size()).stream().filter(s -> s.erro() == null)).hasSizeLessThanOrEqualTo(1);
		assertThat(t.consultar(
				"SELECT count(*) FROM agenda_ocupacao o JOIN agenda_compromisso c ON c.id = o.compromisso_id WHERE c.situacao <> 'cancelado' AND lower(o.periodo) = '"
						+ terca("15:00") + "'"))
				.isLessThanOrEqualTo(1);
	}

	@Test
	void QA_mesma_mensagem_com_inicios_diferentes_em_paralelo_grava_um_compromisso_e_todos_recebem_o_mesmo() throws Exception {
		var t = AgendaDeTeste.nova();
		t.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		var tarefas = new ArrayList<Callable<?>>();
		for (int i = 0; i < 8; i++) {
			Instant inicio = terca("09:00").plus(Duration.ofHours(i));
			tarefas.add(() -> t.operacoes.marcar(t.com(t.pedidoDaIa(inicio), null, false, false, "wa-unica", 1L)));
		}
		var saidas = disparar(tarefas);
		soDominio(saidas, "mesma mensagem");
		var ids = saidas.stream().filter(s -> s.erro() == null).map(s -> ((Compromisso) s.valor()).id()).distinct().toList();
		assertThat(saidas.stream().filter(s -> s.erro() != null).map(Saida::codigo)).as("nenhuma recusa: a mensagem é idempotente").isEmpty();
		assertThat(ids).hasSize(1);
		assertThat(t.contar("agenda_compromisso")).isEqualTo(1);
		assertThat(t.contar("agenda_ocupacao")).isEqualTo(1);
		assertThat(t.contar("agenda_evento")).isEqualTo(1);
	}
}
