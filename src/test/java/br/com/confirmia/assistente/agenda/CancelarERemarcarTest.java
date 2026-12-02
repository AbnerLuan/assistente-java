package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.simple.JdbcClient;

/** CAG1.6: cancelar libera o horário na mesma transação; remarcar troca as ocupações de uma vez (quem lê de fora vê o velho ou o novo) e, falhando, mantém o original. */
@Timeout(180)
class CancelarERemarcarTest {

	private static List<java.time.Instant> inicios(List<Opcao> opcoes) {
		return opcoes.stream().map(Opcao::inicio).toList();
	}

	@Test
	void cancelar_apaga_as_ocupacoes_e_o_horario_volta_a_oferta() {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		assertThat(inicios(t.livres(t.corteId, terca("09:00"), terca("18:00"), 50))).doesNotContain(terca("15:00"));

		var cancelado = t.operacoes.cancelar(c.id(), Autor.painel(7));

		assertThat(cancelado.situacao()).isEqualTo(Situacao.CANCELADO);
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + c.id())).isZero();
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + c.id() + " AND tipo = 'cancelado'")).isEqualTo(1);
		assertThat(inicios(t.livres(t.corteId, terca("09:00"), terca("18:00"), 50))).contains(terca("15:00"));
		// e o horário pode ser marcado de novo
		assertThat(t.operacoes.marcar(t.pedidoDoPainel(terca("15:00"))).id()).isNotEqualTo(c.id());
	}

	@Test
	void remarcar_para_horario_ocupado_mantem_o_original_intacto() {
		var t = AgendaDeTeste.nova();
		t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var b = t.operacoes.marcar(t.pedidoDoPainel(terca("16:00")));

		var erro = AgendaDeTeste.erro(() -> t.operacoes.remarcar(b.id(), terca("15:30"), null, Autor.painel(7)));

		assertThat(erro.codigo()).isEqualTo("horario_ocupado");
		assertThat(erro.alternativas()).isNotEmpty();
		var depois = t.repositorio.compromisso(b.id(), false).orElseThrow();
		assertThat(depois.inicio()).isEqualTo(terca("16:00"));
		assertThat(depois.fim()).isEqualTo(terca("17:00"));
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + b.id())).as("a ocupação velha voltou com a transação")
				.isEqualTo(1);
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + b.id() + " AND tipo = 'remarcado'")).isZero();
	}

	@Test
	void remarcar_troca_as_ocupacoes_e_grava_o_evento() {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var remarcado = t.operacoes.remarcar(c.id(), terca("11:00"), null, Autor.painel(7));
		assertThat(remarcado.inicio()).isEqualTo(terca("11:00"));
		assertThat(remarcado.situacao()).isEqualTo(Situacao.MARCADO);
		assertThat(inicios(t.livres(t.corteId, terca("09:00"), terca("18:00"), 50))).contains(terca("15:00")).doesNotContain(terca("11:00"));
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + c.id()
				+ " AND tipo = 'remarcado' AND de_inicio IS NOT NULL AND para_inicio IS NOT NULL"))
				.isEqualTo(1);
	}

	@Test
	void cag1_6_leitura_concorrente_durante_duzentas_remarcacoes_nunca_ve_zero_nem_dois_conjuntos() throws Exception {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var leitor = JdbcClient.create(t.fonte);
		var rodando = new AtomicBoolean(true);
		var leituras = new AtomicInteger();
		var anomalias = new AtomicInteger();
		var leitura = CompletableFuture.runAsync(() -> {
			while (rodando.get()) {
				long n = leitor.sql("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = ?").param(c.id()).query(Long.class).single();
				leituras.incrementAndGet();
				if (n != 1) {
					anomalias.incrementAndGet();
				}
			}
		});
		for (int i = 0; i < 200; i++) {
			t.operacoes.remarcar(c.id(), i % 2 == 0 ? terca("16:00") : terca("15:00"), null, Autor.painel(7));
		}
		rodando.set(false);
		leitura.get();
		assertThat(leituras.get()).as("o leitor rodou durante as remarcações").isGreaterThan(20);
		assertThat(anomalias.get()).as("leituras com zero ou dois conjuntos de ocupações").isZero();
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE tipo = 'remarcado'")).isEqualTo(200);
	}
}
