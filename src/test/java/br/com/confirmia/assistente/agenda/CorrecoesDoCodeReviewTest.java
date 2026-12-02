package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Achados do /code-review da AG1: cada um com o cenário que falhava antes da correção. */
class CorrecoesDoCodeReviewTest {

	private static PedidoDeMarcacao livre(AgendaDeTeste t, String hora, boolean encaixe, String observacao) {
		return new PedidoDeMarcacao(t.agendaId, null, "Reunião", terca(hora), terca(hora).plusSeconds(3600), Map.of(Tipo.PROFISSIONAL, t.carlaId),
				new PedidoDeMarcacao.Contato(null, "Equipe", null), Origem.PAINEL, encaixe, false, observacao, null, Autor.painel(7));
	}

	@Test
	void remarcar_livre_para_cima_de_um_encaixe_e_horario_ocupado() {
		var t = AgendaDeTeste.nova();
		t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), null, true, false, null, null));
		var reuniao = t.operacoes.marcar(livre(t, "17:00", false, ""));
		assertThat(AgendaDeTeste.erro(() -> t.operacoes.remarcar(reuniao.id(), terca("15:00"), null, Autor.painel(7))).codigo()).isEqualTo("horario_ocupado");
		assertThat(t.repositorio.compromisso(reuniao.id(), false).orElseThrow().inicio()).isEqualTo(terca("17:00"));
	}

	@Test
	void remarcar_livre_com_recurso_que_deixou_de_ser_ativo_e_recurso_invalido() {
		var t = AgendaDeTeste.nova();
		var reuniao = t.operacoes.marcar(livre(t, "17:00", false, ""));
		// A AG2 não deixa desativar o último profissional pela configuração (DAG2.9): o estado vem direto do repositório
		t.repositorio.atualizarRecurso(new Recurso(t.carlaId, t.agendaId, Tipo.PROFISSIONAL, "Carla", null, 0, false));
		assertThat(AgendaDeTeste.erro(() -> t.operacoes.remarcar(reuniao.id(), terca("16:00"), null, Autor.painel(7))).codigo()).isEqualTo("recurso_invalido");
		assertThat(t.repositorio.compromisso(reuniao.id(), false).orElseThrow().inicio()).isEqualTo(terca("17:00"));
	}

	@Test
	void instant_min_na_janela_nao_estoura() {
		var t = AgendaDeTeste.nova();
		assertThat(t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, t.corteId, Instant.MIN, terca("18:00"), null, null, 3)))
				.hasSizeLessThanOrEqualTo(3);
	}

	@Test
	void so_a_equipe_remove_bloqueio() {
		var t = AgendaDeTeste.nova();
		var b = t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "férias", Autor.painel(7)));
		assertThatThrownBy(() -> t.operacoes.removerBloqueio(b.id(), Autor.ia())).isInstanceOf(IllegalArgumentException.class);
		assertThat(t.contar("agenda_bloqueio")).isEqualTo(1);
		t.operacoes.removerBloqueio(b.id(), Autor.grupo());
		assertThat(t.contar("agenda_bloqueio")).isZero();
	}

	@Test
	void salvar_agenda_nova_devolve_ativa_false() {
		var t = AgendaDeTeste.nova();
		var base = Agenda.padrao("Nova", "America/Sao_Paulo", AgendaDeTeste.SEG_A_SEX).comAtiva(true);
		var salva = t.configuracao.salvarAgenda(base);
		assertThat(salva.ativa()).isFalse();
		assertThat(t.repositorio.agenda(salva.id()).orElseThrow().ativa()).isFalse();
	}

	@Test
	void observacao_e_motivo_nulos_valem_como_vazios() {
		var t = AgendaDeTeste.nova();
		assertThat(t.operacoes.marcar(livre(t, "15:00", false, null)).observacao()).isEmpty();
		assertThat(t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), null, Autor.painel(7))).motivo()).isEmpty();
	}
}
