package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;

/** CAG5.2 (DG5.9 e DG5.10): com a confirmação enviada e a conversa em {@code ia}, "sim" confirma pela ferramenta; "não posso, tem sexta?" consulta e remarca, e o novo horário a menos de 24 h não recebe outra confirmação. */
class RespostaDaConfirmacaoTest extends BaseDaConfirmacao {

	private long marcado(long conversa) {
		var c = operacoesDaAgenda
				.marcar(new PedidoDeMarcacao(1, 1L, null, sexta(10, 0), null, null, new PedidoDeMarcacao.Contato(conversa, "Ana", null), Origem.PAINEL, false,
						false, "", null, Autor.painel(7)));
		// criado há cinco dias (o evento só aceita inclusão: o dono o ajusta)
		semearAg("UPDATE agenda_evento SET em = em - interval '5 days' WHERE compromisso_id = " + c.id());
		semearAg("UPDATE agenda_compromisso SET criado_em = criado_em - interval '5 days' WHERE id = " + c.id());
		return c.id();
	}

	@Test
	void cag5_2_sim_confirma_com_evento_confirmado_da_ia_e_o_bloco_mostra_a_confirmacao_pedida() {
		long conversa = conversaDe(CLI, "Ana");
		ligar("ia_primeiro");
		long c = marcado(conversa);
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);

		roteiro(ferramenta("agenda_confirmar", Map.of("compromisso_id", c)), responder("Confirmado! Até amanhã."));
		cicloCom("sim");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(c).query(String.class).single()).isEqualTo("confirmado");
		assertThat(jdbc.sql("SELECT origem FROM agenda_evento WHERE compromisso_id = ? AND tipo = 'confirmado'").param(c).query(String.class).single())
				.isEqualTo("ia");
		assertThat(chamadas().getFirst().usuario()).contains("(confirmação pedida em 15/10)");
		assertThat(enviadasAo(CLI)).last().isEqualTo("Confirmado! Até amanhã.");
	}

	@Test
	void cag5_2_outro_horario_consulta_remarca_e_nao_pede_confirmacao_de_novo_a_menos_de_24_h() {
		long conversa = conversaDe(CLI, "Ana");
		ligar("ia_primeiro");
		long c = marcado(conversa);
		assertThat(laco.voltarEmCadaCliente()).isEqualTo(1);

		roteiro(ferramenta("agenda_horarios", Map.of("servico_id", 1, "a_partir_de", "2026-10-16")),
				ferramenta("agenda_remarcar", Map.of("compromisso_id", c, "novo_inicio", "2026-10-16T15:00:00-03:00")),
				responder("Remarcado para sexta, 16/10, às 15:00."));
		cicloCom("não posso, tem sexta à tarde?");
		assertThat(jdbc.sql("SELECT inicio FROM agenda_compromisso WHERE id = ?").param(c).query(java.sql.Timestamp.class).single().toInstant())
				.isEqualTo(sexta(15, 0));
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		assertThat(linhasDeEnvio(c, "confirmacao")).as("a reserva é do horário antigo; o novo está a menos de 24 h").hasSize(1);
		assertThat(enviadasAo(CLI).stream().filter(t -> t.contains("Confirmando")).count()).isEqualTo(1);
		assertThat(relogio.instant()).isAfter(sexta(0, 0).minus(Duration.ofDays(2)));
	}
}
