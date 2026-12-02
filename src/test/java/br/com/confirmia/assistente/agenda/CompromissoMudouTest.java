package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/** Spec AG4, DG4.7: toda operação que grava {@code agenda_evento} publica {@link CompromissoMudou} depois do commit, com o id do evento; o que não grava evento não publica. */
class CompromissoMudouTest {

	private static long eventoId(AgendaDeTeste t, long compromissoId, String tipo) {
		return t.consultar("SELECT max(id) FROM agenda_evento WHERE compromisso_id = " + compromissoId + " AND tipo = '" + tipo + "'");
	}

	@Test
	void cada_operacao_publica_o_evento_que_gravou() {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDaIa(terca("15:00")));
		assertThat(t.eventos).containsExactly(new CompromissoMudou(c.id(), eventoId(t, c.id(), "criado"), "criado", Origem.IA));

		t.operacoes.remarcar(c.id(), terca("16:00"), null, Autor.painel(7));
		assertThat(t.eventos).last().isEqualTo(new CompromissoMudou(c.id(), eventoId(t, c.id(), "remarcado"), "remarcado", Origem.PAINEL));

		t.operacoes.cancelar(c.id(), Autor.ia());
		assertThat(t.eventos).last().isEqualTo(new CompromissoMudou(c.id(), eventoId(t, c.id(), "cancelado"), "cancelado", Origem.IA));

		var p = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("11:00")), null, false, true, null, null));
		t.operacoes.aprovar(p.id(), Autor.painel(7));
		assertThat(t.eventos).last().isEqualTo(new CompromissoMudou(p.id(), eventoId(t, p.id(), "aprovado"), "aprovado", Origem.PAINEL));

		var q = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("14:00")), null, false, true, null, null));
		t.relogio.avancar(Duration.ofHours(13));
		t.operacoes.expirarVencidos();
		assertThat(t.eventos).contains(new CompromissoMudou(q.id(), eventoId(t, q.id(), "expirado"), "expirado", Origem.SISTEMA));
		assertThat(t.eventos.stream().filter(e -> e instanceof CompromissoMudou).count()).as("criado, remarcado, cancelado, criado, aprovado, criado, expirado")
				.isEqualTo(7);
	}

	@Test
	void operacao_que_volta_ou_repete_nao_publica() {
		var t = AgendaDeTeste.nova();
		t.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		var pedido = t.com(t.pedidoDaIa(terca("15:00")), null, false, false, "WA-1", 1L);
		t.operacoes.marcar(pedido);
		assertThat(t.eventos).hasSize(1);
		t.operacoes.marcar(pedido);
		assertThat(t.eventos).as("a mesma mensagem devolve o compromisso sem evento novo").hasSize(1);
		var erro = AgendaDeTeste.erro(() -> t.operacoes.marcar(t.pedidoDaIa(terca("15:00"))));
		assertThat(erro.codigo()).isEqualTo("horario_ocupado");
		assertThat(t.eventos).as("a transação que volta não publica").hasSize(1);
	}
}
