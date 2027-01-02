package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.Mockito.doReturn;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;

/** CART.6 (spec RT): o agendamento feito antes da trava é aprovado depois dela; o contato, agora fora da lista, não recebe a confirmação. */
class EfeitosRestritosDaAgendaTest extends BaseDaAgendaNaIa {

	@MockitoSpyBean
	private ContatosIgnorados ignorados;

	@Test
	void cart6_aprovado_nao_escreve_a_contato_fora_da_lista() {
		semearAg("UPDATE agenda SET modo_ia = 'sugere' WHERE id = 1");
		ligar("ia_primeiro");
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T15:00:00-03:00", "nome", "Ana")), responder("Reservei."));
		cicloCom("quero cortar o cabelo");
		assertThat(enviadasAo(CLI)).containsExactly("Reservei.");
		esperarAte(() -> aplicados() == 1, 15);

		doReturn(true).when(ignorados).restrito(numA, CLI);
		operacoesDaAgenda.aprovar(jdbc.sql("SELECT max(id) FROM agenda_compromisso").query(Long.class).single(), Autor.painel(7));
		esperarAte(() -> aplicados() == 2, 15);
		assertThat(aplicados()).as("o evento fica completo e não volta pelo varredor").isEqualTo(2);
		assertThat(enviadasAo(CLI)).as("nada novo ao contato").containsExactly("Reservei.");
	}

	private long aplicados() {
		return jdbc.sql("SELECT count(*) FROM agenda_envio WHERE tipo = 'efeitos_aplicados'").query(Long.class).single();
	}
}
