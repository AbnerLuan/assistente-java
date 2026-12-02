package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CAG1.1: 50 marcações simultâneas (uma conexão por transação, partida por CountDownLatch) no mesmo recurso e início: exatamente uma grava (um compromisso, uma ocupação, um evento criado) e
 * as outras 49 recebem {@code horario_ocupado} com alternativas, sem compromisso órfão. Quebra: 50 threads em recursos diferentes gravam 50.
 */
@Timeout(180)
class ConcorrenciaDaMarcacaoTest {

	private static final int THREADS = 50;

	private record Resultado(Compromisso compromisso, ErroDaAgenda erro) {
	}

	private static List<Resultado> disparar(List<Callable<Compromisso>> tarefas) throws Exception {
		var partida = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(tarefas.size());
		try {
			var futuros = new ArrayList<Future<Resultado>>();
			for (var tarefa : tarefas) {
				futuros.add(pool.submit(() -> {
					partida.await();
					try {
						return new Resultado(tarefa.call(), null);
					}
					catch (ErroDaAgenda erro) {
						return new Resultado(null, erro);
					}
				}));
			}
			partida.countDown();
			var resultados = new ArrayList<Resultado>();
			for (var futuro : futuros) {
				resultados.add(futuro.get(150, TimeUnit.SECONDS));
			}
			return resultados;
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void cag1_1_cinquenta_marcacoes_no_mesmo_horario_gravam_uma_e_recusam_quarenta_e_nove() throws Exception {
		var t = AgendaDeTeste.nova();
		var tarefas = new ArrayList<Callable<Compromisso>>();
		for (int i = 0; i < THREADS; i++) {
			tarefas.add(() -> t.operacoes.marcar(t.pedidoDoPainel(terca("15:00"))));
		}
		var resultados = disparar(tarefas);

		assertThat(resultados.stream().filter(r -> r.compromisso() != null)).hasSize(1);
		var recusadas = resultados.stream().filter(r -> r.erro() != null).toList();
		assertThat(recusadas).hasSize(THREADS - 1);
		assertThat(recusadas).allSatisfy(r -> {
			assertThat(r.erro().codigo()).isEqualTo("horario_ocupado");
			assertThat(r.erro().alternativas()).as("alternativas do motor").isNotEmpty().hasSizeLessThanOrEqualTo(3);
			assertThat(r.erro().alternativas()).noneMatch(o -> o.inicio().equals(terca("15:00")));
		});
		assertThat(t.contar("agenda_compromisso")).isEqualTo(1);
		assertThat(t.contar("agenda_ocupacao")).isEqualTo(1);
		assertThat(t.contar("agenda_evento WHERE tipo = 'criado'")).isEqualTo(1);
		assertThat(t.consultar("SELECT count(*) FROM agenda_compromisso c WHERE NOT EXISTS (SELECT 1 FROM agenda_ocupacao o WHERE o.compromisso_id = c.id)"))
				.as("compromisso órfão")
				.isZero();
	}

	@Test
	void quebra_cinquenta_marcacoes_em_recursos_diferentes_gravam_cinquenta() throws Exception {
		var t = AgendaDeTeste.nova();
		long livre = t.servico("Sem recurso listado", 60, null, null, 0, true);
		var profissionais = new ArrayList<Long>();
		for (int i = 0; i < THREADS; i++) {
			profissionais.add(t.recurso(Tipo.PROFISSIONAL, "Pro " + i, i));
		}
		var tarefas = new ArrayList<Callable<Compromisso>>();
		for (long profissional : profissionais) {
			tarefas.add(() -> t.operacoes
					.marcar(t.com(t.pedido(livre, terca("15:00"), Origem.PAINEL), Map.of(Tipo.PROFISSIONAL, profissional), false, false, null, null)));
		}
		var resultados = disparar(tarefas);

		assertThat(resultados).allSatisfy(r -> assertThat(r.erro()).isNull());
		assertThat(t.contar("agenda_compromisso")).isEqualTo(THREADS);
		assertThat(t.contar("agenda_ocupacao")).isEqualTo(THREADS);
		assertThat(t.contar("agenda_evento")).isEqualTo(THREADS);
	}
}
