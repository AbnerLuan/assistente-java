package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Spec N, CAN.2: a abertura dos marcos do teste fala "no seu negócio" e nenhum texto do marco diz "clínica". */
class MarcoTextosTest {

	@Test
	void can2_abertura_do_dia_3_e_do_dia_20_dizem_no_seu_negocio() {
		assertThat(Marco.DIA_3.abertura()).isEqualTo("Os primeiros dias do Deu Retorno no seu negócio.");
		assertThat(Marco.DIA_20.abertura()).isEqualTo("Vinte dias de teste: o resultado do Deu Retorno no seu negócio.");
	}

	@Test
	void can2_nenhum_marco_diz_clinica() {
		for (Marco m : Marco.values()) {
			assertThat(m.titulo() + " " + m.abertura()).doesNotContainIgnoringCase("clínica").doesNotContainIgnoringCase("clinica");
		}
	}
}
