package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.h;
import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG1.15 (com o banco): as regras de oferta são da IA e a equipe as ultrapassa (DA10); ninguém marca no passado; a IA respeita limite de futuros, serviço marcável, expediente, bloqueio,
 * antecedência e horizonte; a máquina de estados vale pelas operações. Mais o portão fechado e os ids de nada.
 */
class RegrasPorOrigemTest {

	private static String codigo(Runnable acao) {
		return AgendaDeTeste.erro(acao).codigo();
	}

	private static PedidoDeMarcacao daConversa(AgendaDeTeste t, PedidoDeMarcacao p, String wa) {
		return t.com(p, null, false, false, wa, 1L);
	}

	@Test
	void ninguem_marca_no_passado() {
		var t = AgendaDeTeste.nova();
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDoPainel(h("2026-10-12T09:00"))))).isEqualTo("no_passado");
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(h("2026-10-12T09:00"))))).isEqualTo("no_passado");
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		assertThat(codigo(() -> t.operacoes.remarcar(c.id(), h("2026-10-12T09:00"), null, Autor.painel(7)))).isEqualTo("no_passado");
	}

	@Test
	void a_ia_so_marca_o_que_o_motor_ofereceria_agora() {
		var t = AgendaDeTeste.nova();
		t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "reunião", Autor.painel(7)));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("20:00"))))).as("fora do expediente").isEqualTo("fora_da_oferta");
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("09:10"))))).as("fora da grade").isEqualTo("fora_da_oferta");
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("10:00"))))).as("em bloqueio").isEqualTo("fora_da_oferta");
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(h("2026-10-12T11:00"))))).as("antes da antecedência (agora 10:00 + 120 min)")
				.isEqualTo("fora_da_oferta");
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(h("2026-11-16T09:00"))))).as("além do horizonte de 30 dias").isEqualTo("fora_da_oferta");
		assertThat(t.contar("agenda_compromisso")).isZero();

		var ok = t.operacoes.marcar(t.pedidoDaIa(terca("09:00")));
		assertThat(ok.origem()).isEqualTo(Origem.IA);
		assertThat(ok.situacao()).isEqualTo(Situacao.MARCADO);
		// ocupado continua sendo horario_ocupado (cabe nas regras)
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("09:00"))))).isEqualTo("horario_ocupado");
	}

	@Test
	void a_equipe_marca_fora_do_expediente_fora_da_grade_e_em_bloqueio() {
		var t = AgendaDeTeste.nova();
		t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "reunião", Autor.painel(7)));
		assertThat(t.operacoes.marcar(t.pedidoDoPainel(terca("20:00"))).inicio()).isEqualTo(terca("20:00"));
		assertThat(t.operacoes.marcar(t.pedidoDoPainel(terca("10:00"))).inicio()).isEqualTo(terca("10:00"));
		assertThat(t.operacoes.marcar(t.pedidoDoPainel(terca("14:10"))).inicio()).isEqualTo(terca("14:10"));
		var grupo = t.pedido(t.corteId, h("2026-10-17T10:00"), Origem.GRUPO);
		assertThat(t.operacoes.marcar(grupo).origem()).as("sábado, sem expediente").isEqualTo(Origem.GRUPO);
		assertThat(t.consultar("SELECT count(*) FROM agenda_compromisso WHERE criado_por IS NOT NULL")).as("só o painel grava o usuário").isEqualTo(3);
	}

	@Test
	void a_ia_respeita_o_limite_de_futuros_por_contato() {
		var t = AgendaDeTeste.nova();
		t.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		for (int i = 0; i < 3; i++) {
			t.operacoes.marcar(daConversa(t, t.pedidoDaIa(terca(String.format("%02d:00", 9 + i))), "wa-" + i));
		}
		assertThat(codigo(() -> t.operacoes.marcar(daConversa(t, t.pedidoDaIa(terca("14:00")), "wa-3")))).isEqualTo("limite_de_futuros");
		// o limite é da IA: a equipe passa; e quem cancelou libera uma vaga
		assertThat(t.operacoes.marcar(daConversa(t, t.pedidoDoPainel(terca("14:00")), "wa-4")).id()).isPositive();
		assertThat(t.contar("agenda_compromisso")).isEqualTo(4);
	}

	@Test
	void servico_que_a_ia_nao_pode_marcar_e_compromisso_livre_so_da_equipe() {
		var t = AgendaDeTeste.nova();
		long manual = t.servico("Só pela equipe", 30, null, null, 0, false, t.carlaId);
		assertThat(codigo(() -> t.operacoes.marcar(t.pedido(manual, terca("09:00"), Origem.IA)))).isEqualTo("servico_nao_marcavel_pela_ia");
		assertThat(t.operacoes.marcar(t.pedido(manual, terca("09:00"), Origem.PAINEL)).id()).isPositive();

		var livre = new PedidoDeMarcacao(t.agendaId, null, "Reunião", terca("13:00"), terca("14:00"), Map.of(Tipo.PROFISSIONAL, t.carlaId),
				new PedidoDeMarcacao.Contato(null, "Equipe", null),
				Origem.PAINEL, false, false, "", null, Autor.painel(7));
		var marcado = t.operacoes.marcar(livre);
		assertThat(marcado.servicoId()).isNull();
		assertThat(marcado.fim()).isEqualTo(terca("14:00"));
		// o livre ocupa o recurso: o motor não oferece 13:00
		assertThat(t.livres(t.corteId, terca("09:00"), terca("18:00"), 50)).extracting(Opcao::inicio).doesNotContain(terca("13:00"), terca("13:30"));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedido(manual, terca("13:00"), Origem.PAINEL)))).isEqualTo("horario_ocupado");
		// IA não marca livre
		assertThat(codigo(
				() -> t.operacoes.marcar(new PedidoDeMarcacao(t.agendaId, null, "x", terca("15:00"), terca("16:00"), Map.of(Tipo.PROFISSIONAL, t.carlaId),
						new PedidoDeMarcacao.Contato(null, "Equipe", null), Origem.IA, false, false, "", null, Autor.ia()))))
				.isEqualTo("servico_nao_marcavel_pela_ia");
		// sem título, sem fim ou sem recurso: validação por campo
		assertThatThrownBy(() -> t.operacoes
				.marcar(new PedidoDeMarcacao(t.agendaId, null, "", terca("15:00"), null, null, new PedidoDeMarcacao.Contato(null, "Equipe", null),
						Origem.PAINEL, false, false, "", null, Autor.painel(7))))
				.isInstanceOfSatisfying(ErrosDeValidacao.class,
						e -> assertThat(e.campos()).containsOnlyKeys("titulo", "fim", "recursos"));
	}

	@Test
	void recurso_de_outra_agenda_inativo_ou_do_tipo_errado_e_invalido() {
		var t = AgendaDeTeste.nova();
		var outra = t.configuracao.salvarAgenda(Agenda.padrao("Outra", "America/Sao_Paulo", AgendaDeTeste.SEG_A_SEX));
		long deOutra = t.configuracao.salvarRecurso(new Recurso(null, outra.id(), Tipo.PROFISSIONAL, "Dani", null, 0, true)).id();
		long inativa = t.configuracao.salvarRecurso(new Recurso(null, t.agendaId, Tipo.PROFISSIONAL, "Inativa", null, 1, false)).id();
		long livre = t.servico("Sem lista", 60, null, null, 0, true);
		assertThat(codigo(
				() -> t.operacoes.marcar(t.com(t.pedido(livre, terca("15:00"), Origem.PAINEL), Map.of(Tipo.PROFISSIONAL, deOutra), false, false, null, null))))
				.isEqualTo("recurso_invalido");
		assertThat(codigo(
				() -> t.operacoes.marcar(t.com(t.pedido(livre, terca("15:00"), Origem.PAINEL), Map.of(Tipo.PROFISSIONAL, inativa), false, false, null, null))))
				.isEqualTo("recurso_invalido");
		assertThat(
				codigo(() -> t.operacoes.marcar(t.com(t.pedido(livre, terca("15:00"), Origem.PAINEL), Map.of(Tipo.SALA, t.carlaId), false, false, null, null))))
				.isEqualTo("recurso_invalido");
		// sem listar recurso no serviço, usa um profissional ativo qualquer (DA9)
		assertThat(t.operacoes.marcar(t.pedido(livre, terca("15:00"), Origem.PAINEL)).recursos()).extracting(RecursoEscolhido::id).containsExactly(t.carlaId);
	}

	@Test
	void a_maquina_de_estados_pelas_operacoes() {
		var t = AgendaDeTeste.nova();
		var autor = Autor.painel(7);
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		assertThat(codigo(() -> t.operacoes.aprovar(c.id(), autor))).as("marcado não se aprova").isEqualTo("transicao_invalida");
		assertThat(codigo(() -> t.operacoes.marcarAtendido(c.id(), autor))).as("antes do início").isEqualTo("transicao_invalida");
		assertThat(codigo(() -> t.operacoes.marcarFalta(c.id(), autor))).isEqualTo("transicao_invalida");
		assertThat(t.operacoes.confirmar(c.id(), autor).situacao()).isEqualTo(Situacao.CONFIRMADO);
		assertThat(codigo(() -> t.operacoes.confirmar(c.id(), autor))).isEqualTo("transicao_invalida");
		assertThat(t.operacoes.remarcar(c.id(), terca("16:00"), null, autor).situacao()).as("remarcar volta para marcado").isEqualTo(Situacao.MARCADO);

		t.relogio.avancar(Duration.ofDays(2));
		assertThat(t.operacoes.marcarFalta(c.id(), autor).situacao()).isEqualTo(Situacao.FALTOU);
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + c.id())).as("falta mantém a ocupação (indicadores)")
				.isEqualTo(1);
		assertThat(t.operacoes.marcarAtendido(c.id(), autor).situacao()).as("correção da equipe").isEqualTo(Situacao.ATENDIDO);
		assertThat(codigo(() -> t.operacoes.cancelar(c.id(), autor))).isEqualTo("transicao_invalida");
		assertThat(codigo(() -> t.operacoes.remarcar(c.id(), h("2026-10-20T10:00"), null, autor))).isEqualTo("transicao_invalida");

		var d = t.operacoes.marcar(t.pedidoDoPainel(h("2026-10-20T10:00")));
		assertThat(t.operacoes.cancelar(d.id(), autor).situacao()).isEqualTo(Situacao.CANCELADO);
		assertThat(codigo(() -> t.operacoes.cancelar(d.id(), autor))).isEqualTo("transicao_invalida");
		assertThat(codigo(() -> t.operacoes.cancelar(999_999, autor))).isEqualTo("nao_encontrado");
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE por = 7"))
				.isEqualTo(t.consultar("SELECT count(*) FROM agenda_evento WHERE origem = 'painel'"));
	}

	@Test
	void pendente_remarcado_ganha_novo_prazo_e_continua_pendente() {
		var t = AgendaDeTeste.nova();
		var p = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), null, false, true, null, null));
		t.relogio.avancar(Duration.ofHours(2));
		var r = t.operacoes.remarcar(p.id(), terca("16:00"), null, Autor.painel(7));
		assertThat(r.situacao()).isEqualTo(Situacao.PENDENTE);
		assertThat(r.pendenteAte()).isEqualTo(t.relogio.instant().plus(Duration.ofMinutes(720)));
	}

	@Test
	void com_o_portao_fechado_tudo_recusa_sem_ler_tabela_da_agenda() {
		var t = new AgendaDeTeste(PostgresDeTeste.migrado(), 1, false);
		assertThat(codigo(() -> t.motor.horariosLivres(new ConsultaDeHorarios(1, 1, terca("09:00"), terca("18:00"), null, null, 3))))
				.isEqualTo("agenda_desligada");
		assertThat(codigo(() -> t.operacoes.cancelar(1, Autor.painel(7)))).isEqualTo("agenda_desligada");
		assertThat(codigo(() -> t.operacoes.expirarVencidos())).isEqualTo("agenda_desligada");
		assertThat(codigo(() -> t.configuracao.garantirPadrao())).isEqualTo("agenda_desligada");
	}

	@Test
	void bloqueio_so_da_equipe_e_remover_o_que_nao_existe() {
		var t = AgendaDeTeste.nova();
		assertThatThrownBy(() -> t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "x", Autor.ia())))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(codigo(() -> t.operacoes.removerBloqueio(12345, Autor.painel(7)))).isEqualTo("nao_encontrado");
		assertThatThrownBy(() -> t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("11:00"), terca("10:00"), "x", Autor.painel(7))))
				.isInstanceOf(ErrosDeValidacao.class);
		var grupo = t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "x", Autor.grupo()));
		assertThat(grupo.origem()).isEqualTo("grupo");
	}
}
