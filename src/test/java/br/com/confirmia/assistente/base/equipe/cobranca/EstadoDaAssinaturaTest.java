package br.com.confirmia.assistente.base.equipe.cobranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.base.equipe.cobranca.EstadoDaAssinatura.Entrada;
import br.com.confirmia.assistente.base.equipe.cobranca.EstadoDaAssinatura.Estado;
import br.com.confirmia.assistente.base.equipe.cobranca.EstadoDaAssinatura.Parcela;
import br.com.confirmia.assistente.base.equipe.cobranca.EstadoDaAssinatura.Regras;

/**
 * Spec A, D2, CAA.3: o estado calculado dos fatos. A tabela de casos: teste em curso; teste vencido sem cobrança nos dias 1, 4, 5, 14 e 15; cobrança vencida nos mesmos dias; cobrança
 * paga; duas em aberto (vale a mais antiga); cortesia vigente, sem prazo e vencida; suspensão manual; {@code cancelar_em} hoje e amanhã; estornado e contestado (D17); a virada do dia.
 */
class EstadoDaAssinaturaTest {

	private static final Regras REGRAS = new Regras(5, 15);
	private static final LocalDate HOJE = LocalDate.of(2026, 11, 20);

	private static Entrada fatos(LocalDate fimDoTeste, List<Parcela> parcelas) {
		return new Entrada(false, null, false, fimDoTeste, false, fimDoTeste, parcelas);
	}

	private static Estado estado(Entrada entrada, LocalDate hoje) {
		return EstadoDaAssinatura.calcular(entrada, hoje, REGRAS).estado();
	}

	@Test
	void teste_em_curso_e_no_ultimo_dia_e_teste() {
		assertThat(estado(fatos(HOJE.plusDays(10), List.of()), HOJE)).isEqualTo(Estado.TESTE);
		assertThat(estado(fatos(HOJE, List.of()), HOJE)).isEqualTo(Estado.TESTE);
	}

	@ParameterizedTest(name = "teste vencido ha {0} dia(s) sem cobranca -> {1}")
	@CsvSource({"1,ATRASADA", "4,ATRASADA", "5,SUSPENSA", "14,SUSPENSA", "15,CANCELADA"})
	void teste_vencido_sem_cobranca_conta_do_ultimo_dia_do_teste(int dias, Estado esperado) {
		var f = fatos(HOJE.minusDays(dias), List.of());
		var r = EstadoDaAssinatura.calcular(f, HOJE, REGRAS);
		assertThat(r.estado()).isEqualTo(esperado);
		assertThat(r.diasDeAtraso()).isEqualTo(dias);
	}

	@ParameterizedTest(name = "cobranca vencida ha {0} dia(s) -> {1}")
	@CsvSource({"0,ATIVA", "1,ATRASADA", "4,ATRASADA", "5,SUSPENSA", "14,SUSPENSA", "15,CANCELADA"})
	void cobranca_vencida_conta_do_vencimento(int dias, Estado esperado) {
		var f = fatos(HOJE.minusDays(60), List.of(new Parcela("pendente", HOJE.minusDays(dias))));
		assertThat(estado(f, HOJE)).isEqualTo(esperado);
		var atrasada = fatos(HOJE.minusDays(60), List.of(new Parcela("atrasado", HOJE.minusDays(dias))));
		assertThat(estado(atrasada, HOJE)).isEqualTo(esperado);
	}

	@Test
	void cobranca_paga_e_ativa_e_o_teste_vencido_com_cobranca_paga_nao_atrasa() {
		assertThat(estado(fatos(HOJE.minusDays(30), List.of(new Parcela("pago", HOJE.minusDays(30)))), HOJE)).isEqualTo(Estado.ATIVA);
	}

	@Test
	void duas_em_aberto_vale_a_mais_antiga() {
		var f = fatos(HOJE.minusDays(90), List.of(new Parcela("atrasado", HOJE.minusDays(6)), new Parcela("pendente", HOJE.minusDays(1))));
		var r = EstadoDaAssinatura.calcular(f, HOJE, REGRAS);
		assertThat(r.estado()).isEqualTo(Estado.SUSPENSA);
		assertThat(r.diasDeAtraso()).isEqualTo(6);
	}

	@Test
	void cobranca_pendente_ainda_nao_vencida_nao_atrasa() {
		assertThat(estado(fatos(HOJE.minusDays(3), List.of(new Parcela("pendente", HOJE))), HOJE)).isEqualTo(Estado.ATIVA);
		assertThat(estado(fatos(HOJE.minusDays(3), List.of(new Parcela("pendente", HOJE.plusDays(2)))), HOJE)).isEqualTo(Estado.ATIVA);
	}

	@Test
	void cortesia_vigente_nada_atrasa_e_sem_prazo_tambem() {
		var comTeste = new Entrada(false, null, false, HOJE.plusDays(2), true, HOJE.plusDays(2), List.of(new Parcela("atrasado", HOJE.minusDays(30))));
		assertThat(estado(comTeste, HOJE)).isEqualTo(Estado.TESTE);
		var semPrazo = new Entrada(false, null, false, HOJE.minusDays(40), true, HOJE.minusDays(40), List.of());
		assertThat(estado(semPrazo, HOJE)).isEqualTo(Estado.ATIVA);
	}

	@Test
	void cortesia_vencida_volta_a_regra_normal_contando_do_fim_dela() {
		// o teste acabou ha 40 dias; a cortesia foi ate ha 3 dias: o atraso conta do ultimo dia gratis
		var f = new Entrada(false, null, false, HOJE.minusDays(40), false, HOJE.minusDays(3), List.of());
		var r = EstadoDaAssinatura.calcular(f, HOJE, REGRAS);
		assertThat(r.estado()).isEqualTo(Estado.ATRASADA);
		assertThat(r.diasDeAtraso()).isEqualTo(3);
	}

	@Test
	void suspensao_manual_vale_mesmo_sem_atraso_e_o_cancelamento_vence_a_suspensao() {
		var suspensa = new Entrada(false, null, true, HOJE.plusDays(5), false, HOJE.plusDays(5), List.of());
		assertThat(estado(suspensa, HOJE)).isEqualTo(Estado.SUSPENSA);
		var cancelada = new Entrada(false, HOJE, true, HOJE.plusDays(5), false, HOJE.plusDays(5), List.of());
		assertThat(estado(cancelada, HOJE)).isEqualTo(Estado.CANCELADA);
	}

	/** Spec X, lote 6 (X20, CAX20.5): a conta de teste não vence nem atrasa; cancelada e suspensa pela equipe continuam valendo. */
	@Test
	void conta_de_teste_fica_em_teste_com_teste_vencido_e_cobranca_em_atraso_mas_nao_desfaz_cancelamento_nem_suspensao_da_equipe() {
		var parcelas = List.of(new Parcela("atrasado", HOJE.minusDays(40)));
		assertThat(estado(new Entrada(false, null, false, HOJE.minusDays(60), false, HOJE.minusDays(60), parcelas, true), HOJE)).isEqualTo(Estado.TESTE);
		assertThat(EstadoDaAssinatura.calcular(new Entrada(false, null, false, HOJE.minusDays(60), false, HOJE.minusDays(60), parcelas, true), HOJE, REGRAS)
				.diasDeAtraso()).isZero();
		assertThat(estado(new Entrada(false, null, false, HOJE.minusDays(60), false, HOJE.minusDays(60), parcelas), HOJE)).as("a conta comum cancela")
				.isEqualTo(Estado.CANCELADA);
		assertThat(estado(new Entrada(true, null, false, null, false, null, List.of(), true), HOJE)).isEqualTo(Estado.CANCELADA);
		assertThat(estado(new Entrada(false, HOJE, false, null, false, null, List.of(), true), HOJE)).isEqualTo(Estado.CANCELADA);
		assertThat(estado(new Entrada(false, null, true, HOJE.plusDays(5), false, HOJE.plusDays(5), List.of(), true), HOJE)).isEqualTo(Estado.SUSPENSA);
	}

	@Test
	void cancelar_em_hoje_cancela_e_amanha_ainda_nao() {
		assertThat(estado(new Entrada(false, HOJE, false, null, false, null, List.of()), HOJE)).isEqualTo(Estado.CANCELADA);
		assertThat(estado(new Entrada(false, HOJE.plusDays(1), false, null, false, null, List.of()), HOJE)).isEqualTo(Estado.ATIVA);
		assertThat(estado(new Entrada(true, null, false, null, false, null, List.of()), HOJE)).as("cancelada gravada e terminal").isEqualTo(Estado.CANCELADA);
	}

	@Test
	void estornado_e_contestado_nao_contam_como_pago_nem_como_vencimento_em_aberto() {
		for (String estado : List.of("estornado", "contestado")) {
			var f = fatos(HOJE.minusDays(30), List.of(new Parcela(estado, HOJE.minusDays(20))));
			assertThat(estado(f, HOJE)).as(estado + " nao suspende sozinho").isEqualTo(Estado.ATIVA);
		}
	}

	@Test
	void cobranca_cancelada_no_asaas_nao_conta_e_o_teste_volta_a_valer() {
		var f = fatos(HOJE.minusDays(6), List.of(new Parcela("cancelado", HOJE.minusDays(6))));
		assertThat(estado(f, HOJE)).isEqualTo(Estado.SUSPENSA);
	}

	@Test
	void a_virada_do_dia_no_fuso_da_instalacao() {
		var zona = ZoneId.of("America/Sao_Paulo");
		// vencimento em 15/11: o 5o dia de atraso e 20/11
		var f = fatos(HOJE.minusDays(60), List.of(new Parcela("pendente", LocalDate.of(2026, 11, 15))));
		LocalDate antes = Instant.parse("2026-11-21T02:59:59Z").atZone(zona).toLocalDate();
		LocalDate depois = Instant.parse("2026-11-21T03:00:00Z").atZone(zona).toLocalDate();
		assertThat(antes).isEqualTo(LocalDate.of(2026, 11, 20));
		assertThat(estado(f, antes)).as("23:59:59 do dia 20 em Sao Paulo").isEqualTo(Estado.SUSPENSA);
		assertThat(estado(f, depois)).as("00:00:00 do dia 21").isEqualTo(Estado.SUSPENSA);
		var quatro = fatos(HOJE.minusDays(60), List.of(new Parcela("pendente", LocalDate.of(2026, 11, 16))));
		assertThat(estado(quatro, antes)).isEqualTo(Estado.ATRASADA);
		assertThat(estado(quatro, depois)).as("a virada leva ao 5o dia").isEqualTo(Estado.SUSPENSA);
	}
}
