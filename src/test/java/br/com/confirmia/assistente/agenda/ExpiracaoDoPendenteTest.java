package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/** CAG1.9: o pendente vencido vira cancelado, as ocupações saem, o evento expirado é gravado e CompromissoExpirado é publicado; o ainda válido não muda e rodar de novo não repete. */
class ExpiracaoDoPendenteTest {

	@Test
	void cag1_9_vence_so_o_vencido_uma_vez() {
		var t = AgendaDeTeste.nova();
		var a = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), null, false, true, null, null));
		assertThat(a.situacao()).isEqualTo(Situacao.PENDENTE);
		assertThat(a.pendenteAte()).isEqualTo(t.relogio.instant().plus(Duration.ofMinutes(720)));
		t.relogio.avancar(Duration.ofHours(6));
		var b = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("16:00")), null, false, true, null, null));
		t.relogio.avancar(Duration.ofHours(7));

		assertThat(t.operacoes.expirarVencidos()).isEqualTo(1);

		var expirado = t.repositorio.compromisso(a.id(), false).orElseThrow();
		assertThat(expirado.situacao()).isEqualTo(Situacao.CANCELADO);
		assertThat(expirado.pendenteAte()).isNull();
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + a.id())).isZero();
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + a.id() + " AND tipo = 'expirado' AND origem = 'sistema'"))
				.isEqualTo(1);
		assertThat(t.eventos).filteredOn(e -> e instanceof CompromissoExpirado).containsExactly(new CompromissoExpirado(a.id(), t.agendaId));
		assertThat(t.livres(t.corteId, terca("09:00"), terca("18:00"), 50)).extracting(Opcao::inicio).contains(terca("15:00")).doesNotContain(terca("16:00"));
		// o ainda válido não mudou
		assertThat(t.repositorio.compromisso(b.id(), false).orElseThrow().situacao()).isEqualTo(Situacao.PENDENTE);
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + b.id())).isEqualTo(1);

		// de novo: nada a vencer e nenhum evento a mais
		assertThat(t.operacoes.expirarVencidos()).isZero();
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE tipo = 'expirado'")).isEqualTo(1);
		assertThat(t.eventos).filteredOn(e -> e instanceof CompromissoExpirado).hasSize(1);
	}

	@Test
	void aprovado_deixa_de_expirar() {
		var t = AgendaDeTeste.nova();
		var a = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), null, false, true, null, null));
		var aprovado = t.operacoes.aprovar(a.id(), Autor.painel(7));
		assertThat(aprovado.situacao()).isEqualTo(Situacao.MARCADO);
		assertThat(aprovado.pendenteAte()).isNull();
		t.relogio.avancar(Duration.ofHours(30));
		assertThat(t.operacoes.expirarVencidos()).isZero();
	}
}
