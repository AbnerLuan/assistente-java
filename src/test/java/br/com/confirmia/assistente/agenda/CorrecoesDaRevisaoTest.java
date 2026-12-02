package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.agenda.application.OperacoesDaAgendaPadrao;
import br.com.confirmia.assistente.agenda.domain.Intervalo;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Correções da revisão da AG1: idempotência na corrida, horário duplo sem pedido de encaixe, impasse do banco e o padrão com fuso inválido. */
class CorrecoesDaRevisaoTest {

	private static String codigo(Runnable acao) {
		return AgendaDeTeste.erro(acao).codigo();
	}

	@Test
	void cag1_14_a_corrida_deterministica_devolve_o_compromisso_da_outra_chamada() throws Exception {
		var t = AgendaDeTeste.nova();
		t.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		var pedido = t.com(t.pedidoDaIa(terca("15:00")), null, false, false, "wa-corrida", 1L);
		var outraThread = Executors.newSingleThreadExecutor();
		var gravado = new Compromisso[1];
		var espiao = new RepositorioDaAgenda(JdbcClient.create(t.fonte)) {
			private boolean primeira = true;

			@Override
			public Optional<Compromisso> compromissoPorMensagem(long conversaId, String waMsgId) {
				var vazio = super.compromissoPorMensagem(conversaId, waMsgId);
				if (primeira) {
					primeira = false;
					// T2 já leu "ainda não há": T1 grava e confirma antes de T2 avaliar o horário
					try {
						gravado[0] = outraThread.submit(() -> t.operacoes.marcar(pedido)).get(60, TimeUnit.SECONDS);
					}
					catch (Exception erro) {
						throw new IllegalStateException(erro);
					}
				}
				return vazio;
			}
		};
		var t2 = new OperacoesDaAgendaPadrao(espiao, t.portao, t.motor, t.transacao, t.relogio, t.eventos::add);
		try {
			var devolvido = t2.marcar(pedido);
			assertThat(gravado[0]).isNotNull();
			assertThat(devolvido.id()).as("T2 devolve o que T1 gravou, não horario_ocupado").isEqualTo(gravado[0].id());
		}
		finally {
			outraThread.shutdownNow();
		}
		assertThat(t.contar("agenda_compromisso")).isEqualTo(1);
		assertThat(t.contar("agenda_ocupacao")).isEqualTo(1);
		assertThat(t.contar("agenda_evento")).isEqualTo(1);
	}

	@Test
	void compromisso_livre_sem_encaixe_nao_passa_por_cima_de_ocupacao_de_encaixe() {
		var t = AgendaDeTeste.nova();
		t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), null, true, false, null, null));
		var livre = new PedidoDeMarcacao(t.agendaId, null, "Reunião", terca("15:00"), terca("16:00"), Map.of(Tipo.PROFISSIONAL, t.carlaId),
				new PedidoDeMarcacao.Contato(null, "Equipe", null),
				Origem.PAINEL, false, false, "", null, Autor.painel(7));
		assertThat(codigo(() -> t.operacoes.marcar(livre))).isEqualTo("horario_ocupado");
		assertThat(t.contar("agenda_compromisso")).isEqualTo(1);
		var comEncaixe = new PedidoDeMarcacao(t.agendaId, null, "Reunião", terca("15:00"), terca("16:00"), Map.of(Tipo.PROFISSIONAL, t.carlaId),
				new PedidoDeMarcacao.Contato(null, "Equipe", null),
				Origem.PAINEL, true, false, "", null, Autor.painel(7));
		assertThat(t.operacoes.marcar(comEncaixe).encaixe()).isTrue();
	}

	@Test
	void remarcar_para_horario_com_ocupacao_de_encaixe_e_recusado() {
		var t = AgendaDeTeste.nova();
		t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), null, true, false, null, null));
		var y = t.operacoes.marcar(t.pedidoDoPainel(terca("17:00")));
		assertThat(codigo(() -> t.operacoes.remarcar(y.id(), terca("15:00"), null, Autor.painel(7)))).isEqualTo("horario_ocupado");
		assertThat(t.repositorio.compromisso(y.id(), false).orElseThrow().inicio()).isEqualTo(terca("17:00"));
	}

	@Test
	void remarcar_nao_herda_o_encaixe_para_o_horario_novo() {
		var t = AgendaDeTeste.nova();
		t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var encaixado = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), null, true, false, null, null));
		assertThat(codigo(() -> t.operacoes.remarcar(encaixado.id(), terca("15:00"), null, Autor.painel(7)))).as("o encaixe não vale para o horário novo")
				.isEqualTo("horario_ocupado");
		assertThat(t.repositorio.compromisso(encaixado.id(), false).orElseThrow().encaixe()).as("falhou: segue como estava").isTrue();
		var livre = t.operacoes.remarcar(encaixado.id(), terca("16:00"), null, Autor.painel(7));
		assertThat(livre.encaixe()).isFalse();
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + livre.id() + " AND encaixe")).isZero();
	}

	@Test
	void impasse_do_banco_vira_horario_ocupado() {
		var t = AgendaDeTeste.nova();
		var impasse = new RepositorioDaAgenda(JdbcClient.create(t.fonte)) {
			@Override
			public void inserirOcupacao(long compromissoId, long recursoId, Intervalo periodo, boolean encaixe) {
				throw new DeadlockLoserDataAccessException("impasse",
						new org.postgresql.util.PSQLException("impasse", org.postgresql.util.PSQLState.DEADLOCK_DETECTED));
			}
		};
		var t2 = new OperacoesDaAgendaPadrao(impasse, t.portao, t.motor, t.transacao, t.relogio, t.eventos::add);
		var erro = AgendaDeTeste.erro(() -> t2.marcar(t.pedidoDoPainel(terca("15:00"))));
		assertThat(erro.codigo()).isEqualTo("horario_ocupado");
		assertThat(erro.alternativas()).isNotEmpty();
		assertThat(t.contar("agenda_compromisso")).isZero();
	}

	@Test
	void padrao_com_fuso_invalido_mantem_o_horario_e_usa_o_fuso_da_instalacao() {
		var t = new AgendaDeTeste(PostgresDeTeste.migrado(), 1, true, java.time.ZoneId.of("America/Manaus"));
		t.dados.horario = "{\"seg\":[[\"08:00\",\"12:00\"]]}";
		t.dados.fuso = "Lugar/Nenhum";
		t.configuracao.garantirPadrao();
		var agenda = t.repositorio.agendas().get(0);
		assertThat(agenda.fuso()).isEqualTo("America/Manaus");
		assertThat(agenda.expedienteJson()).contains("08:00").contains("12:00");
		assertThat(List.of(agenda.nome())).containsExactly("Agenda");
	}
}
