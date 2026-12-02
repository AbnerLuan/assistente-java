package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/**
 * CAG8.1 pelo lado dos laços da AG5 que a {@link DesligarAAgendaTest} não exercita: com a função desligada nem o lembrete nem o aviso do dia ("sem confirmação") saem, e religar os traz de
 * volta (nada foi marcado como pulado). A oferta da lista de espera (AG6) e o resumo do dia (AG7) entram na integração com essas specs.
 */
class DesligarAAgendaNosAvisosTest extends BaseDaConfirmacao {

	@Test
	void cag8_1_desligada_o_lembrete_nao_sai_e_religada_na_hora_ele_sai() {
		semearAg("UPDATE agenda SET lembrete_min_antes = 120, confirmacao_ativa = false WHERE id = 1");
		long c = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(14, 0), "confirmado");
		ligarAFuncao(false);
		sextaAs(12, 0);

		assertThat(laco.voltarEmCadaCliente()).as("desligada, nenhum lembrete").isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(linhasDeEnvio(c, "lembrete")).as("nada foi marcado como pulado").isEmpty();

		ligarAFuncao(true);

		assertThat(laco.voltarEmCadaCliente()).as("religada, o lembrete ainda dentro da tolerância sai").isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(estadoDoEnvio(c, "lembrete")).isEqualTo("enviada");
	}

	@Test
	void cag8_1_desligada_o_aviso_sem_confirmacao_do_dia_nao_sai_e_religada_sai() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		long c = compromisso("Ana Souza", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		passarEVoltar(1);
		assertThat(estadoDoEnvio(c, "confirmacao")).isEqualTo("enviada");
		ligarAFuncao(false);
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30));

		laco.voltarEmCadaCliente();

		assertThat(enviadasAo(GRUPO_INTERNO)).as("desligada, nenhum aviso ao grupo").isEmpty();
		assertThat(contarDaAgenda("agenda_aviso_do_dia")).isZero();

		ligarAFuncao(true);
		laco.voltarEmCadaCliente();

		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(1);
	}
}
