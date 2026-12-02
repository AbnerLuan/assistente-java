package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;

/**
 * CAG2.12 (spec AG2), corrida: duas saídas simultâneas de profissionais diferentes não podem deixar a agenda sem ninguém. A trava da linha da agenda serializa as duas: o teste segura a trava
 * numa conexão à parte e prova que a desativação espera por ela (sem a trava ela terminaria na hora), e depois que, soltada, só uma das duas passa.
 */
class UltimoProfissionalEmParaleloTest {

	@Test
	void a_desativacao_espera_a_trava_da_agenda_e_so_uma_de_duas_saidas_passa() throws Exception {
		var t = AgendaDeTeste.nova();
		long bia = t.recurso(Tipo.PROFISSIONAL, "Bia", 1);
		try (Connection c = t.fonte.getConnection()) {
			c.setAutoCommit(false);
			try (var s = c.createStatement()) {
				s.execute("SELECT id FROM agenda WHERE id = " + t.agendaId + " FOR UPDATE");
			}
			var carla = CompletableFuture.supplyAsync(() -> saida(t, t.carlaId, "Carla"));
			var outra = CompletableFuture.supplyAsync(() -> saida(t, bia, "Bia"));
			try {
				carla.get(1, TimeUnit.SECONDS);
				throw new AssertionError("a desativação não esperou a trava da agenda");
			}
			catch (TimeoutException esperado) {
				// bloqueada pela trava, como deve ser
			}
			assertThat(outra.isDone()).as("a outra também espera").isFalse();
			c.commit();
			int passaram = 0;
			for (var f : new CompletableFuture<?>[]{carla, outra}) {
				try {
					f.get(10, TimeUnit.SECONDS);
					passaram++;
				}
				catch (ExecutionException recusada) {
					assertThat(recusada.getCause()).isInstanceOf(ErrosDeValidacao.class);
				}
			}
			assertThat(passaram).as("só uma das duas saídas passa").isEqualTo(1);
		}
		assertThat(t.repositorio.contarProfissionaisAtivos(t.agendaId)).isEqualTo(1);
	}

	private static Recurso saida(AgendaDeTeste t, long id, String nome) {
		return t.configuracao.salvarRecurso(new Recurso(id, t.agendaId, Tipo.PROFISSIONAL, nome, null, 0, false));
	}
}
