package br.com.confirmia.assistente.base.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/** Spec LD, CALD.2 (unidade): a normalização do WhatsApp e a lista de DDDs. Números inventados. */
class NumeroDeWhatsappTest {

	@ParameterizedTest
	@ValueSource(strings = {"(42) 99999-9999", "42999999999", "+55 42 99999-9999", "5542999999999", "  42 9 9999 9999 "})
	void cald2_as_formas_comuns_viram_55_ddd_numero(String entrada) {
		assertThat(NumeroDeWhatsapp.normalizar(entrada)).contains("5542999999999");
	}

	@Test
	void cald2_aceita_8_ou_9_digitos_depois_do_ddd() {
		assertThat(NumeroDeWhatsapp.normalizar("(42) 3333-4444")).contains("554233334444");
		assertThat(NumeroDeWhatsapp.normalizar("554233334444")).contains("554233334444");
	}

	@ParameterizedTest
	@ValueSource(strings = {"(42) 89999-9999", "42899999999", "+1 415 555 2671", "14155552671", "(42) 6333-4444", "(42) 7333-4444", "(42) 8333-4444",
			"(42) 9333-4444", "(42) 1333-4444", "55429999999"})
	void cald2_formato_brasileiro_celular_de_9_digitos_comeca_em_9_e_fixo_de_8_em_2_a_5(String entrada) {
		assertThat(NumeroDeWhatsapp.normalizar(entrada)).isEmpty();
	}

	@Test
	void cald2_um_numero_de_11_digitos_que_comeca_com_55_e_do_ddd_55() {
		assertThat(NumeroDeWhatsapp.normalizar("55999999999")).contains("5555999999999");
	}

	@ParameterizedTest
	@ValueSource(strings = {"(20) 99999-9999", "20999999999", "5520999999999", "123456789", "429999999", "55429999999999", "4299999999999", "", "abc",
			"10999999999"})
	void cald2_ddd_inexistente_e_tamanho_fora_de_10_a_13_digitos_sao_recusados(String entrada) {
		assertThat(NumeroDeWhatsapp.normalizar(entrada)).isEmpty();
	}

	@Test
	void cald2_so_digitos_ignora_o_resto() {
		assertThat(NumeroDeWhatsapp.soDigitos("(42) 90000-0001 x")).isEqualTo("42900000001");
	}
}
