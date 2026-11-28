package br.com.confirmia.assistente.base.equipe.cobranca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.equipe.cobranca.ValorDaAssinatura.Condicao;

/**
 * Spec A, D15b, CAA.32: o valor de um vencimento. Os números abaixo são de TESTE (nenhum preço do produto): o código não conhece o preço, só calcula.
 */
class ValorDaAssinaturaTest {

	private static final LocalDate DIA = LocalDate.of(2026, 12, 10);
	private static final long BASE = 10_000;

	private static Condicao c(String tipo, Long valor, LocalDate inicio, LocalDate fim, LocalDate encerrada) {
		return new Condicao(1, tipo, valor, inicio, fim, encerrada);
	}

	@Test
	void sem_condicao_e_o_preco_da_versao() {
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(), DIA)).isEqualTo(BASE);
	}

	@Test
	void preco_especial_substitui_o_preco() {
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("preco_especial", 7_000L, DIA, null, null)), DIA)).isEqualTo(7_000);
	}

	@Test
	void desconto_percentual_abate_do_preco() {
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_percentual", 1_000L, DIA, null, null)), DIA)).isEqualTo(9_000);
	}

	@Test
	void desconto_percentual_arredonda_o_desconto_para_baixo_ao_centavo() {
		// 33,33% de 297,00: o desconto e 98,99 (9899,01 centavos, para baixo) e sobram 198,01
		assertThat(ValorDaAssinatura.calcular(29_700, List.of(c("desconto_percentual", 3_333L, DIA, null, null)), DIA)).isEqualTo(19_801);
	}

	@Test
	void desconto_em_valor_e_especial_mais_desconto() {
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", 1_500L, DIA, null, null)), DIA)).isEqualTo(8_500);
		var ambas = List.of(c("preco_especial", 8_000L, DIA, null, null), c("desconto_percentual", 1_000L, DIA, null, null));
		assertThat(ValorDaAssinatura.calcular(BASE, ambas, DIA)).as("o desconto vem depois do especial").isEqualTo(7_200);
	}

	@Test
	void condicao_que_comeca_ou_acaba_exatamente_no_vencimento_vale() {
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", 1_000L, DIA, null, null)), DIA)).isEqualTo(9_000);
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", 1_000L, DIA.minusDays(30), DIA, null)), DIA)).isEqualTo(9_000);
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", 1_000L, DIA.plusDays(1), null, null)), DIA)).as("ainda nao comecou")
				.isEqualTo(BASE);
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", 1_000L, DIA.minusDays(30), DIA.minusDays(1), null)), DIA)).as("ja acabou")
				.isEqualTo(BASE);
	}

	@Test
	void condicao_encerrada_nao_conta() {
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", 1_000L, DIA.minusDays(5), null, DIA.minusDays(1))), DIA)).isEqualTo(BASE);
	}

	@Test
	void cortesia_vigente_nao_cobra_nada() {
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("cortesia", null, DIA, DIA.plusDays(10), null)), DIA)).isZero();
	}

	@Test
	void desconto_que_zera_ou_passa_do_preco_e_recusado() {
		assertThatThrownBy(() -> ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", BASE, DIA, null, null)), DIA))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ValorDaAssinatura.calcular(BASE, List.of(c("desconto_valor", BASE + 1, DIA, null, null)), DIA))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(ValorDaAssinatura.calcular(BASE, List.of(c("desconto_percentual", 9_999L, DIA, null, null)), DIA)).as("99,99% deixa 1 centavo: vale")
				.isEqualTo(1);
	}
}
