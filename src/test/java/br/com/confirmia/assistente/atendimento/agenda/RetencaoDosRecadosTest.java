package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/** CAGD.13 e DAGD.14: a limpeza apaga o texto da proposta vencida, e a exclusão por titular tira os itens dele e o registro do canal. */
class RetencaoDosRecadosTest extends BaseDoAgente {

	private static final String BIA = "5542966660001" + SUFIXO;

	private void propor() {
		clienteComHorario(90, BIA, "Bia", 13);
		roteiro(ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa segunda");
		assertThat(recadosComTexto()).isEqualTo(1);
	}

	@Test
	void cagd13_a_limpeza_vence_a_proposta_e_apaga_o_texto() {
		propor();
		retencao.expurgar(LocalDateTime.of(2026, 10, 17, 4, 0));
		assertThat(estadoDoRecado()).isEqualTo("vencida");
		assertThat(recadosComTexto()).isZero();
	}

	@Test
	void a_exclusao_do_cliente_final_tira_o_item_dele() {
		propor();
		retencao.apagarTitular(numA, BIA);
		assertThat(contarDaAgenda("agenda_recado_item")).isZero();
	}

	@Test
	void a_exclusao_de_quem_pediu_tira_o_recado_do_canal() {
		propor();
		retencao.apagarTitular(numA, "554277770001" + SUFIXO);
		assertThat(contarDaAgenda("agenda_recado")).isZero();
		assertThat(contarDaAgenda("agenda_recado_item")).isZero();
	}
}
