package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.equipe.FuncoesLiberadas;

/**
 * Spec AG4, DG4.2 e CAG4.1 (a parte do portão): a agenda vale para o número só com a chave geral, a função do cliente, o número apontando para uma agenda ativa e o
 * {@code modo_ia} diferente de {@code desligada}; com o portão do cliente fechado nenhuma tabela da agenda é lida.
 */
class PortaoPorNumeroTest {

	@Test
	void portao_do_cliente_fechado_nao_le_tabela_nenhuma() {
		var jdbc = Mockito.mock(JdbcClient.class);
		var funcoes = Mockito.mock(FuncoesLiberadas.class);
		Mockito.when(funcoes.ligada("agenda")).thenReturn(false);
		assertThat(new PortaoDaAgenda(new PropriedadesDaAgenda(true, 365), funcoes, jdbc).valeParaNumero(1)).as("função desligada").isEmpty();
		Mockito.when(funcoes.ligada("agenda")).thenReturn(true);
		assertThat(new PortaoDaAgenda(new PropriedadesDaAgenda(false, 365), funcoes, jdbc).valeParaNumero(1)).as("chave geral desligada").isEmpty();
		Mockito.verifyNoInteractions(jdbc);
	}

	@Test
	void numero_sem_agenda_agenda_inativa_e_modo_desligada_nao_valem() {
		var t = AgendaDeTeste.nova();
		t.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		assertThat(t.portao.valeParaNumero(1)).as("número sem agenda").isEmpty();
		t.configuracao.apontarNumero(1, t.agendaId);
		assertThat(t.portao.valeParaNumero(1)).as("agenda ainda inativa").isEmpty();

		t.configuracao.ativar(t.agendaId);
		var vale = t.portao.valeParaNumero(1).orElseThrow();
		assertThat(vale.agendaId()).isEqualTo(t.agendaId);
		assertThat(vale.fuso()).isEqualTo("America/Sao_Paulo");
		assertThat(vale.modoIa()).isEqualTo("marca");
		assertThat(vale.ofertas()).isEqualTo(3);
		assertThat(vale.iaAlteraAteHoras()).isEqualTo(2);
		assertThat(vale.sugerirAposFaltas()).isEqualTo(2);
		assertThat(vale.pendenteValidadeMin()).isEqualTo(720);
		assertThat(vale.listaDeEspera()).isTrue();

		t.banco.semearComoDono(1, "UPDATE agenda SET modo_ia = 'desligada' WHERE id = " + t.agendaId);
		assertThat(t.portao.valeParaNumero(1)).as("modo_ia desligada").isEmpty();
		t.banco.semearComoDono(1, "UPDATE agenda SET modo_ia = 'sugere', sugerir_apos_faltas = NULL WHERE id = " + t.agendaId);
		var sugere = t.portao.valeParaNumero(1).orElseThrow();
		assertThat(sugere.modoIa()).isEqualTo("sugere");
		assertThat(sugere.sugerirAposFaltas()).as("sem limite de faltas").isNull();
		assertThat(t.portao.valeParaNumero(99)).as("outro número").isEmpty();
	}
}
