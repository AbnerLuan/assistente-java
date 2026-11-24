package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * CA05.7: o {@code nome_da_copia(base, numero)} do Python (rotas.py:1165-1168), unitário: {@code "base (cópia N)"},
 * cortando a base (em pontos de código, como o {@code len} do Python) para a cópia caber em 100 e tirando os espaços
 * que o corte deixa no fim da base.
 *
 * <p>
 * Interface de produção esperada: {@code agentes.NomeDaCopia} com {@code static String de(String base, String numero)}
 * ({@code numero} é {@code ""} ou {@code " 2"}, {@code " 3"}...) e {@code static final int LIMITE_NOME = 100}.
 */
class NomeDaCopiaTest {

	private static int tamanho(String s) {
		return PythonTexto.tamanho(s);
	}

	@Test
	void ca05_7_sem_numero_e_com_numero() {
		assertThat(NomeDaCopia.de("Vendas", "")).isEqualTo("Vendas (cópia)");
		assertThat(NomeDaCopia.de("Vendas", " 2")).isEqualTo("Vendas (cópia 2)");
		assertThat(NomeDaCopia.de("Vendas", " 13")).isEqualTo("Vendas (cópia 13)");
	}

	@Test
	void ca05_7_o_limite_e_de_100() {
		assertThat(NomeDaCopia.LIMITE_NOME).isEqualTo(100);
	}

	@Test
	void ca05_7_base_curta_nao_e_cortada_nem_perde_espaco() {
		assertThat(NomeDaCopia.de("A", "")).isEqualTo("A (cópia)");
		assertThat(NomeDaCopia.de("(cópia)", "")).isEqualTo("(cópia) (cópia)");
		assertThat(NomeDaCopia.de("D (cópia 2)", "")).isEqualTo("D (cópia 2) (cópia)");
	}

	@Test
	void ca05_7_base_de_100_caracteres_e_cortada_para_a_copia_caber_em_100() {
		String copia = NomeDaCopia.de("n".repeat(100), "");
		assertThat(tamanho(copia)).isEqualTo(100);
		assertThat(copia).isEqualTo("n".repeat(100 - " (cópia)".length()) + " (cópia)");
		String comNumero = NomeDaCopia.de("n".repeat(100), " 12");
		assertThat(tamanho(comNumero)).isEqualTo(100);
		assertThat(comNumero).isEqualTo("n".repeat(100 - " (cópia 12)".length()) + " (cópia 12)");
	}

	@Test
	void ca05_7_base_enorme_cabe_em_100() {
		assertThat(tamanho(NomeDaCopia.de("x".repeat(10_000), ""))).isEqualTo(100);
		assertThat(tamanho(NomeDaCopia.de("x".repeat(10_000), " 99999"))).isEqualTo(100);
	}

	@Test
	void ca05_7_o_corte_conta_pontos_de_codigo_e_nao_unidades_utf16() {
		String emoji = "🎉";
		String copia = NomeDaCopia.de(emoji.repeat(500), "");
		assertThat(tamanho(copia)).isEqualTo(100);
		assertThat(copia).isEqualTo(emoji.repeat(100 - " (cópia)".length()) + " (cópia)");
		assertThat(copia).doesNotContain("�");
		// um surrogate solto no fim do corte seria o sinal de um substring em UTF-16
		for (int i = 0; i < copia.length(); i++) {
			char c = copia.charAt(i);
			if (Character.isHighSurrogate(c)) {
				assertThat(Character.isLowSurrogate(copia.charAt(i + 1))).isTrue();
				i++;
			}
			else {
				assertThat(Character.isLowSurrogate(c)).isFalse();
			}
		}
	}

	@Test
	void ca05_7_espacos_que_o_corte_deixa_no_fim_da_base_saem() {
		// base: 95 "y" + 5 espaços + 50 "z"; o corte em 92 cai dentro dos "y"
		String copia = NomeDaCopia.de("y".repeat(95) + " ".repeat(5) + "z".repeat(50), "");
		assertThat(copia).isEqualTo("y".repeat(92) + " (cópia)");
		// o corte cai exatamente depois de um espaço: 91 "a" + " " + 20 "b" -> "a"*91 + " " -> rstrip -> "a"*91
		String outra = NomeDaCopia.de("a".repeat(91) + " " + "b".repeat(20), "");
		assertThat(outra).isEqualTo("a".repeat(91) + " (cópia)");
		// espaço Unicode (U+3000) no fim do corte também sai (str.rstrip do Python)
		String unicode = NomeDaCopia.de("x".repeat(91) + "　" + "w".repeat(20), "");
		assertThat(unicode).isEqualTo("x".repeat(91) + " (cópia)");
		for (String c : new String[]{copia, outra, unicode}) {
			assertThat(tamanho(c)).isLessThanOrEqualTo(100);
		}
	}

	@Test
	void ca05_7_nomes_estranhos_so_ganham_o_sufixo() {
		assertThat(NomeDaCopia.de("مرحبا (cópia)", "")).isEqualTo("مرحبا (cópia) (cópia)");
		assertThat(NomeDaCopia.de("a\u0000b", " 2")).isEqualTo("a\u0000b (cópia 2)");
	}
}
