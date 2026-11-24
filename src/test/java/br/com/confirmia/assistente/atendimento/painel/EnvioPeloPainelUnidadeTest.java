package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.atendimento.EnvioNaConversa;

/**
 * CA14.6 (unitarios exigidos): {@code EnvioNaConversa.validarTexto} e {@code validarChave}, estaticos, sem Spring. Levantam
 * {@link IllegalArgumentException} (o ValueError do Python) com o texto do 422. Portado de test_ca25_9_validar_texto_tipos_errados,
 * test_ca25_9_texto_invalido_422_sem_efeito e test_ca25_4_chave_invalida_422.
 */
class EnvioPeloPainelUnidadeTest {

	private static final String EMOJI = new String(Character.toChars(0x1F600));
	private static final String FAMILIA = new String(Character.toChars(0x1F468)) + "\u200d" + new String(Character.toChars(0x1F469))
			+ "\u200d" + new String(Character.toChars(0x1F467));

	@Test
	void ca14_6_tipos_errados_e_vazio_dao_escreva_a_mensagem() {
		for (Object t : new Object[]{null, 5, 1.5, true, java.util.List.of("a"), java.util.Map.of(), "", "  ", "\n\t \u00a0"}) {
			assertThatThrownBy(() -> EnvioNaConversa.validarTexto(t)).isInstanceOf(IllegalArgumentException.class)
					.hasMessage("escreva a mensagem");
		}
	}

	@Test
	void ca14_6_strip_e_devolvido_e_n_e_tab_internos_passam() {
		assertThat(EnvioNaConversa.validarTexto("  a\nb\tc  ")).isEqualTo("a\nb\tc");
	}

	@Test
	void ca14_6_10000_passa_e_10001_nao_depois_do_strip() {
		assertThat(EnvioNaConversa.validarTexto("a".repeat(10000))).hasSize(10000);
		assertThat(EnvioNaConversa.validarTexto(" " + "a".repeat(10000) + " ")).hasSize(10000);
		assertThatThrownBy(() -> EnvioNaConversa.validarTexto("a".repeat(10001))).hasMessage("a mensagem passa de 10000 caracteres");
	}

	@Test
	void ca14_6_emoji_conta_por_ponto_de_codigo_e_familia_conta_cinco() {
		assertThat(EnvioNaConversa.validarTexto(EMOJI.repeat(10000))).isNotEmpty();
		assertThatThrownBy(() -> EnvioNaConversa.validarTexto(EMOJI.repeat(10001))).hasMessage("a mensagem passa de 10000 caracteres");
		// FAMILIA = 5 pontos de codigo; 2001 * 5 = 10005
		assertThat(FAMILIA.codePointCount(0, FAMILIA.length())).isEqualTo(5);
		assertThat(EnvioNaConversa.validarTexto(FAMILIA.repeat(2000))).isNotEmpty();
		assertThatThrownBy(() -> EnvioNaConversa.validarTexto(FAMILIA.repeat(2001))).hasMessage("a mensagem passa de 10000 caracteres");
	}

	@Test
	void ca14_6_surrogate_solto_da_o_texto_de_surrogate() {
		assertThatThrownBy(() -> EnvioNaConversa.validarTexto("par\ud83dsolto")).hasMessage("texto com caractere inválido (surrogate)");
		assertThatThrownBy(() -> EnvioNaConversa.validarTexto("\ude00")).hasMessage("texto com caractere inválido (surrogate)");
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1, 7, 8, 11, 12, 13, 14, 27, 31, 127, 128, 133, 159})
	void ca14_6_cada_controle_cc_que_nao_e_n_nem_t_da_caractere_de_controle(int ponto) {
		assertThatThrownBy(() -> EnvioNaConversa.validarTexto("a" + (char) ponto + "b")).hasMessage("texto com caractere de controle");
	}

	@Test
	void ca14_6_controle_so_nas_pontas_some_no_strip_se_for_espaco_mas_nao_se_for_cc_puro() {
		// \u0001 nao e espaco: strip nao o tira
		assertThatThrownBy(() -> EnvioNaConversa.validarTexto("\u0001oi")).hasMessage("texto com caractere de controle");
		// \u001f (separador de unidade) e espaco para o str.strip() do Python: sumiria; aqui so o que o Python tiraria
		assertThat(EnvioNaConversa.validarTexto("\u001foi\u001f")).isEqualTo("oi");
	}

	@Test
	void ca14_6_chave_v4_canonica_passa_e_maiuscula_volta_em_minuscula() {
		assertThat(EnvioNaConversa.validarChave("11111111-1111-4111-8111-111111111111")).isEqualTo("11111111-1111-4111-8111-111111111111");
		assertThat(EnvioNaConversa.validarChave("AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA")).isEqualTo("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
	}

	@Test
	void ca14_6_chave_v1_sem_hifen_com_chaves_urn_e_tipos_errados_dao_chave_invalida() {
		for (Object c : new Object[]{"11111111-1111-1111-8111-111111111111", "11111111111141118111111111111111",
				"{11111111-1111-4111-8111-111111111111}", "urn:uuid:11111111-1111-4111-8111-111111111111", "", null, 5,
				"11111111-1111-4111-8111-11111111111", " 11111111-1111-4111-8111-111111111111", "11111111-1111-4111-c111-111111111111",
				"11111111-1111-4111-8111-11111111111g"}) {
			assertThatThrownBy(() -> EnvioNaConversa.validarChave(c)).isInstanceOf(IllegalArgumentException.class)
					.hasMessage("chave inválida: use um UUID v4");
		}
	}

	@Test
	void ca14_6_status_das_recusas_igual_ao_python() {
		assertThat(EnvioNaConversa.STATUS).containsEntry("conversa_ocupada", 409).containsEntry("em_andamento", 409)
				.containsEntry("chave_reutilizada", 409).containsEntry("numero_indisponivel", 409)
				.containsEntry("conversa_nao_autorizada", 409).containsEntry("limite", 429).containsEntry("nao_enviada", 502)
				.hasSize(7);
		assertThat(new EnvioNaConversa.Recusa("limite").codigo()).isEqualTo("limite");
	}
}
