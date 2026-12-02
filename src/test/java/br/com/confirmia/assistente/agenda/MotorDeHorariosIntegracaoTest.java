package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.h;
import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

/** CAG1.3 (com o banco): o que o motor nunca oferece, lido das tabelas (expediente da agenda e do recurso, feriado, bloqueio, antecedência, horizonte, intervalo, dois tipos de recurso). */
class MotorDeHorariosIntegracaoTest {

	private static List<Instant> inicios(List<Opcao> opcoes) {
		return opcoes.stream().map(Opcao::inicio).toList();
	}

	private static List<Opcao> dia(AgendaDeTeste t, long servico, String data) {
		return t.livres(servico, h(data + "T00:00"), h(data + "T23:59"), 100);
	}

	@Test
	void so_oferece_dentro_do_expediente_e_inteiro_na_faixa() {
		var t = AgendaDeTeste.nova();
		var opcoes = dia(t, t.corteId, "2026-10-13");
		assertThat(opcoes).isNotEmpty();
		assertThat(inicios(opcoes)).allSatisfy(i -> assertThat(i).isBetween(terca("09:00"), terca("17:00")));
		// sábado e domingo: sem expediente
		assertThat(dia(t, t.corteId, "2026-10-17")).isEmpty();
		assertThat(dia(t, t.corteId, "2026-10-18")).isEmpty();
	}

	@Test
	void o_expediente_do_recurso_limita_alem_do_da_agenda() {
		var t = AgendaDeTeste.nova();
		t.configuracao.salvarRecurso(new Recurso(t.carlaId, t.agendaId, Tipo.PROFISSIONAL, "Carla", "{\"ter\":[[\"13:00\",\"17:00\"]]}", 0, true));
		assertThat(inicios(dia(t, t.corteId, "2026-10-13"))).isNotEmpty().allSatisfy(i -> assertThat(i).isBetween(terca("13:00"), terca("16:00")));
		assertThat(dia(t, t.corteId, "2026-10-14")).as("quarta: o recurso não tem expediente")
				.isEmpty();
	}

	@Test
	void feriado_zera_o_dia() {
		var t = AgendaDeTeste.nova();
		var atual = t.repositorio.agenda(t.agendaId).orElseThrow();
		t.configuracao.salvarAgenda(new Agenda(atual.id(), atual.nome(), atual.fuso(),
				"{\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"feriados\":[\"2026-10-13\"]}",
				atual.ativa(), atual.modoIa(), atual.antecedenciaMin(), atual.horizonteDias(), atual.passoMin(), atual.ofertas(), atual.maxFuturosPorContato(),
				atual.iaAlteraAteHoras(), atual.distribuicao(), atual.sugerirAposFaltas(), atual.pendenteValidadeMin(), atual.confirmacaoAtiva(),
				atual.confirmacaoHora(),
				atual.lembreteMinAntes(), atual.listaDeEspera(), atual.textoConfirmacao(), atual.textoLembrete()));
		assertThat(dia(t, t.corteId, "2026-10-13")).isEmpty();
		assertThat(dia(t, t.corteId, "2026-10-14")).isNotEmpty();
	}

	@Test
	void bloqueio_da_agenda_e_do_recurso_tiram_os_horarios_que_o_tocam() {
		var t = AgendaDeTeste.nova();
		t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("12:00"), "reunião", Autor.painel(7)));
		assertThat(inicios(dia(t, t.corteId, "2026-10-13"))).doesNotContain(terca("09:30"), terca("10:00"), terca("10:30"), terca("11:00"), terca("11:30"))
				.contains(terca("09:00"),
						terca("12:00"));
		var porRecurso = t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, t.carlaId, terca("14:00"), terca("15:00"), "médico", Autor.painel(7)));
		assertThat(inicios(dia(t, t.corteId, "2026-10-13"))).doesNotContain(terca("13:30"), terca("14:00"), terca("14:30")).contains(terca("15:00"));
		// o bloqueio removido devolve o horário
		t.operacoes.removerBloqueio(porRecurso.id(), Autor.painel(7));
		assertThat(inicios(dia(t, t.corteId, "2026-10-13"))).contains(terca("14:00"));
	}

	@Test
	void antecedencia_e_horizonte() {
		var t = AgendaDeTeste.nova();
		// agora = segunda 10:00 e antecedência de 120 min: nada antes das 12:00
		assertThat(inicios(dia(t, t.corteId, "2026-10-12"))).isNotEmpty().allSatisfy(i -> assertThat(i).isAfterOrEqualTo(h("2026-10-12T12:00")));
		// horizonte de 1 dia: hoje (segunda) e amanhã (terça), nada na quarta
		var atual = t.repositorio.agenda(t.agendaId).orElseThrow();
		t.configuracao.salvarAgenda(new Agenda(atual.id(), atual.nome(), atual.fuso(), atual.expedienteJson(), atual.ativa(), atual.modoIa(),
				atual.antecedenciaMin(), 1, atual.passoMin(),
				atual.ofertas(), atual.maxFuturosPorContato(), atual.iaAlteraAteHoras(), atual.distribuicao(), atual.sugerirAposFaltas(),
				atual.pendenteValidadeMin(),
				atual.confirmacaoAtiva(), atual.confirmacaoHora(), atual.lembreteMinAntes(), atual.listaDeEspera(), atual.textoConfirmacao(),
				atual.textoLembrete()));
		assertThat(dia(t, t.corteId, "2026-10-13")).isNotEmpty();
		assertThat(dia(t, t.corteId, "2026-10-14")).isEmpty();
	}

	@Test
	void intervalo_depois_do_proprio_servico_e_do_compromisso_anterior() {
		var t = AgendaDeTeste.nova();
		long comFolga = t.servico("Com folga", 60, null, null, 30, true, t.carlaId);
		long rapido = t.servico("Rápido", 30, null, null, 0, true, t.carlaId);
		t.operacoes.marcar(t.pedido(comFolga, terca("10:00"), Origem.PAINEL));
		// o compromisso anterior (10:00-11:00 + 30 min de intervalo) segura o rápido até 11:30
		assertThat(inicios(dia(t, rapido, "2026-10-13"))).doesNotContain(terca("10:00"), terca("11:00")).contains(terca("11:30"), terca("09:00"));
		// o próprio intervalo: outro compromisso às 12:00; o serviço com folga (60 + 30) não pode terminar colado nele
		t.operacoes.marcar(t.pedido(rapido, terca("14:00"), Origem.PAINEL));
		assertThat(inicios(dia(t, comFolga, "2026-10-13"))).contains(terca("12:30")).doesNotContain(terca("13:00"), terca("13:30"));
	}

	@Test
	void serviço_com_dois_tipos_so_oferece_inicio_com_um_de_cada_livre() {
		var t = AgendaDeTeste.nova();
		long sala = t.recurso(Tipo.SALA, "Sala", 0);
		long exigeSala = t.servico("Com sala", 60, null, null, 0, true, t.carlaId, sala);
		long soSala = t.servico("Só sala", 60, null, null, 0, true, sala);
		t.operacoes.marcar(t.pedido(soSala, terca("10:00"), Origem.PAINEL));
		assertThat(inicios(dia(t, exigeSala, "2026-10-13"))).doesNotContain(terca("09:30"), terca("10:00"), terca("10:30")).contains(terca("09:00"),
				terca("11:00"));
		assertThat(dia(t, exigeSala, "2026-10-13"))
				.allSatisfy(o -> assertThat(o.recursos()).extracting(RecursoEscolhido::tipo).containsExactly(Tipo.PROFISSIONAL, Tipo.SALA));
	}

	@Test
	void recurso_inativo_do_tipo_exigido_nao_oferece_nada() {
		var t = AgendaDeTeste.nova();
		// A AG2 não deixa desativar o último profissional pela configuração (DAG2.9): o estado vem direto do repositório
		t.repositorio.atualizarRecurso(new Recurso(t.carlaId, t.agendaId, Tipo.PROFISSIONAL, "Carla", null, 0, false));
		assertThat(dia(t, t.corteId, "2026-10-13")).isEmpty();
	}

	@Test
	void cag1_16_texto_com_o_nome_so_com_mais_de_um_profissional_e_distribuicao_pelo_banco() {
		var t = AgendaDeTeste.nova();
		long livre = t.servico("Sem lista", 60, null, null, 0, true);
		var sozinha = t.livres(livre, terca("09:00"), terca("10:00"), 1).get(0);
		assertThat(sozinha.texto()).as("quem atende sozinha não ouve o próprio nome").isEqualTo("terça, 13/10, às 09:00");

		long bia = t.recurso(Tipo.PROFISSIONAL, "Bia", 1);
		assertThat(t.livres(livre, terca("09:00"), terca("10:00"), 1).get(0).texto()).endsWith(", com Carla");
		// equilíbrio: com Carla já com 60 minutos no dia, o horário das 11:00 fica com Bia
		t.operacoes.marcar(t.com(t.pedido(livre, terca("10:00"), Origem.PAINEL), java.util.Map.of(Tipo.PROFISSIONAL, t.carlaId), false, false, null, null));
		var onze = t.livres(livre, terca("11:00"), terca("11:30"), 1).get(0);
		assertThat(onze.recursos()).extracting(RecursoEscolhido::id).containsExactly(bia);
		assertThat(onze.texto()).isEqualTo("terça, 13/10, às 11:00, com Bia");
		assertThat(t.operacoes.marcar(t.pedido(livre, terca("11:00"), Origem.PAINEL)).recursos()).extracting(RecursoEscolhido::id).containsExactly(bia);

		// prioridade: a de menor ordem, mesmo mais carregada
		var atual = t.repositorio.agenda(t.agendaId).orElseThrow();
		t.configuracao.salvarAgenda(new Agenda(atual.id(), atual.nome(), atual.fuso(), atual.expedienteJson(), atual.ativa(), atual.modoIa(),
				atual.antecedenciaMin(), atual.horizonteDias(),
				atual.passoMin(), atual.ofertas(), atual.maxFuturosPorContato(), atual.iaAlteraAteHoras(), "prioridade", atual.sugerirAposFaltas(),
				atual.pendenteValidadeMin(),
				atual.confirmacaoAtiva(), atual.confirmacaoHora(), atual.lembreteMinAntes(), atual.listaDeEspera(), atual.textoConfirmacao(),
				atual.textoLembrete()));
		var tarde = t.livres(livre, terca("15:00"), terca("15:30"), 1).get(0);
		assertThat(tarde.recursos()).extracting(RecursoEscolhido::id).containsExactly(t.carlaId);
	}
}
