package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** B5: o log de falha do envio mostra só os 4 últimos dígitos do telefone. */
class MascaraDoJidNoLogTest {

	@Test
	void mascara_o_telefone_e_guarda_o_sufixo() {
		assertThat(CanalEvolution.mascarado("5500000000001@s.whatsapp.net")).isEqualTo("***0001@s.whatsapp.net");
		assertThat(CanalEvolution.mascarado("120363000000000001@g.us")).isEqualTo("***0001@g.us");
		assertThat(CanalEvolution.mascarado("12")).isEqualTo("***12");
	}
}
