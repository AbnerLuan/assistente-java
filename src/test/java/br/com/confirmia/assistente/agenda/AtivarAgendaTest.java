package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAG1.13: ativar exige pelo menos um serviço ativo e um expediente com alguma faixa, e recusa com o motivo (campo -> mensagem). */
class AtivarAgendaTest {

	@Test
	void cag1_13_sem_servico_ativo_e_sem_expediente_recusa_com_os_dois_motivos() {
		var t = new AgendaDeTeste(PostgresDeTeste.migrado(), 1, true);
		var agenda = t.configuracao.salvarAgenda(Agenda.padrao("Vazia", "America/Sao_Paulo", "{}"));
		t.agendaId = agenda.id();
		assertThat(agenda.ativa()).isFalse();

		assertThatThrownBy(() -> t.configuracao.ativar(agenda.id())).isInstanceOfSatisfying(ErrosDeValidacao.class,
				e -> assertThat(e.campos()).containsKeys("servicos", "expediente"));
		assertThat(t.repositorio.agenda(agenda.id()).orElseThrow().ativa()).isFalse();
	}

	@Test
	void servico_inativo_nao_conta_e_com_um_ativo_e_uma_faixa_ativa() {
		var t = new AgendaDeTeste(PostgresDeTeste.migrado(), 1, true);
		var agenda = t.configuracao.salvarAgenda(Agenda.padrao("Aos poucos", "America/Sao_Paulo", "{}"));
		t.agendaId = agenda.id();
		t.configuracao.salvarServico(new Servico(null, agenda.id(), "Parado", 30, null, null, 0, true, "", false, List.of()));
		assertThatThrownBy(() -> t.configuracao.ativar(agenda.id())).isInstanceOfSatisfying(ErrosDeValidacao.class,
				e -> assertThat(e.campos()).containsKey("servicos"));

		t.configuracao.salvarServico(new Servico(null, agenda.id(), "Corte", 30, null, null, 0, true, "", true, List.of()));
		assertThatThrownBy(() -> t.configuracao.ativar(agenda.id())).isInstanceOfSatisfying(ErrosDeValidacao.class,
				e -> assertThat(e.campos()).containsOnlyKeys("expediente"));

		var atual = t.repositorio.agenda(agenda.id()).orElseThrow();
		t.configuracao.salvarAgenda(new Agenda(atual.id(), atual.nome(), atual.fuso(), AgendaDeTeste.SEG_A_SEX, false, atual.modoIa(), atual.antecedenciaMin(),
				atual.horizonteDias(),
				atual.passoMin(), atual.ofertas(), atual.maxFuturosPorContato(), atual.iaAlteraAteHoras(), atual.distribuicao(), atual.sugerirAposFaltas(),
				atual.pendenteValidadeMin(),
				atual.confirmacaoAtiva(), atual.confirmacaoHora(), atual.lembreteMinAntes(), atual.listaDeEspera(), atual.textoConfirmacao(),
				atual.textoLembrete()));
		t.configuracao.ativar(agenda.id());
		assertThat(t.repositorio.agenda(agenda.id()).orElseThrow().ativa()).isTrue();
		// salvar não desativa, e desativar volta
		t.configuracao.salvarAgenda(t.repositorio.agenda(agenda.id()).orElseThrow().comAtiva(false));
		assertThat(t.repositorio.agenda(agenda.id()).orElseThrow().ativa()).isTrue();
		t.configuracao.desativar(agenda.id());
		assertThat(t.repositorio.agenda(agenda.id()).orElseThrow().ativa()).isFalse();
	}
}
