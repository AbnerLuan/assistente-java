package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Indicadores.OcupacaoDoProfissional;
import br.com.confirmia.assistente.agenda.Indicadores.PorOrigem;

/** CAG8.2: num cenário fixo, cada indicador da DG8.3 é igual ao valor calculado à mão a partir dos eventos e das tabelas do cenário. */
class IndicadoresDaAgendaTest {

	private CenarioDosIndicadores c;
	private Indicadores i;

	@BeforeEach
	void montar() {
		c = new CenarioDosIndicadores(AgendaDeTeste.nova());
		c.montar();
		i = c.indicadores.calcular(c.t.agendaId, CenarioDosIndicadores.DE, CenarioDosIndicadores.ATE, CenarioDosIndicadores.REGRA);
	}

	@Test
	void marcados_por_origem_contam_o_pendente_da_ia_na_aprovacao_e_nao_o_que_expirou() {
		// IA: 101, 102, 103, 104, 105 (criados) e 106 (aprovado em 26/12); 107 expirou, 108 e 109 são de fora do período
		assertThat(i.marcados()).isEqualTo(new PorOrigem(6, 2, 1));
		assertThat(i.marcados().total()).isEqualTo(9);
	}

	@Test
	void marcados_pela_ia_fora_do_horario_com_feriado_fim_de_semana_e_noite() {
		// 102 às 22:30 (noite), 103 no feriado, 104 no sábado e 106 aprovado no sábado (fim de semana); 101 está no horário e 105 é do número sem horário
		var fora = i.foraDoHorario();
		assertThat(fora.total()).isEqualTo(4);
		assertThat(fora.feriado()).isEqualTo(1);
		assertThat(fora.fimDeSemana()).isEqualTo(2);
		assertThat(fora.noite()).isEqualTo(1);
		assertThat(fora.percentual()).isEqualTo(66.7);
	}

	@Test
	void remarcados_cancelados_e_expirados_por_origem() {
		assertThat(i.remarcados()).isEqualTo(new PorOrigem(1, 1, 0));
		assertThat(i.cancelados()).isEqualTo(new PorOrigem(1, 1, 1));
		assertThat(i.expirados()).isEqualTo(1);
	}

	@Test
	void taxa_de_confirmacao_so_conta_a_que_veio_antes_do_inicio() {
		// pedida em 105, 113, 114, 115, 116; confirmada antes do início em 105, 113 e 116 (a de 115 veio depois do início)
		assertThat(i.confirmacao().pedidas()).isEqualTo(5);
		assertThat(i.confirmacao().confirmadas()).isEqualTo(3);
		assertThat(i.confirmacao().taxa()).isEqualTo(60.0);
	}

	@Test
	void faltas_taxa_e_passados_sem_registro() {
		// atendidos: 101, 108, 110, 115, 117, 118, 121; faltou: 102 e 119; sem registro (marcado ou confirmado já terminado): 105, 113, 114, 116, 120
		assertThat(i.faltas().atendidos()).isEqualTo(7);
		assertThat(i.faltas().faltas()).isEqualTo(2);
		assertThat(i.faltas().taxa()).isEqualTo(22.2);
		assertThat(i.faltas().semRegistro()).isEqualTo(5);
	}

	@Test
	void recuperados_pela_lista_de_espera_sao_os_aprovados_depois_de_uma_oferta_e_ainda_de_pe() {
		// 106 teve oferta e foi aprovado no período; 104 teve oferta mas nunca foi aprovado
		assertThat(i.recuperadosPelaEspera()).isEqualTo(1);
	}

	@Test
	void ocupacao_por_profissional_com_pausa_encaixe_corte_feriado_e_bloqueios() {
		// Carla: expediente seg a qui (4 x 540 = 2160, a sexta é feriado) menos terça 60 e quarta 90 (12:00-13:30, os bloqueios se unem) = 2010;
		// ocupados 30 + 45 (pausa) + 20 (encaixe) + 60 + 30 (corte em 28/12 00:00) = 185
		// Bia: só quarta 09:00-12:00 (180) menos o bloqueio dela 09:00-10:00 = 120; ocupados 60
		assertThat(i.ocupacao()).extracting(OcupacaoDoProfissional::nome).containsExactly("Carla", "Bia");
		var carla = i.ocupacao().get(0);
		assertThat(carla.minutosDeExpediente()).isEqualTo(2010);
		assertThat(carla.minutosOcupados()).isEqualTo(185);
		assertThat(carla.percentual()).isEqualTo(9.2);
		var bia = i.ocupacao().get(1);
		assertThat(bia.minutosDeExpediente()).isEqualTo(120);
		assertThat(bia.minutosOcupados()).isEqualTo(60);
		assertThat(bia.percentual()).isEqualTo(50.0);
	}

	@Test
	void periodo_sem_nada_zera_tudo_e_os_percentuais_ficam_nulos() {
		var vazio = c.indicadores.calcular(null, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 7), CenarioDosIndicadores.REGRA);

		assertThat(vazio.marcados().total()).isZero();
		assertThat(vazio.foraDoHorario().percentual()).isNull();
		assertThat(vazio.confirmacao().taxa()).isNull();
		assertThat(vazio.faltas().taxa()).isNull();
	}

	@Test
	void todas_as_agendas_dao_o_mesmo_que_a_unica_e_agenda_inexistente_e_nao_encontrada() {
		var todas = c.indicadores.calcular(null, CenarioDosIndicadores.DE, CenarioDosIndicadores.ATE, CenarioDosIndicadores.REGRA);
		assertThat(todas).isEqualTo(i);
		assertThatThrownBy(() -> c.indicadores.calcular(999_999L, CenarioDosIndicadores.DE, CenarioDosIndicadores.ATE, CenarioDosIndicadores.REGRA))
				.isInstanceOfSatisfying(ErroDaAgenda.class, e -> assertThat(e.codigo()).isEqualTo("nao_encontrado"));
	}

	@Test
	void sem_regra_nada_conta_como_fora_do_horario() {
		var semRegra = c.indicadores.calcular(c.t.agendaId, CenarioDosIndicadores.DE, CenarioDosIndicadores.ATE, ForaDoHorario.NUNCA);
		assertThat(semRegra.foraDoHorario().total()).isZero();
		assertThat(semRegra.foraDoHorario().percentual()).isEqualTo(0.0);
	}

	@Test
	void so_a_agenda_do_cliente_entra_o_que_foi_calculado_nao_grava_nada() {
		long antes = c.t.contar("agenda_evento");
		c.indicadores.calcular(null, CenarioDosIndicadores.DE, CenarioDosIndicadores.ATE, CenarioDosIndicadores.REGRA);
		assertThat(c.t.contar("agenda_evento")).isEqualTo(antes);
		assertThat(c.indicadores.temMovimento(CenarioDosIndicadores.DE, CenarioDosIndicadores.ATE)).isTrue();
		assertThat(c.indicadores.temMovimento(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 7))).isFalse();
	}
}
