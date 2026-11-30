package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;

/**
 * Spec U5, lote 7, U19c (CAU5.19.3): os exemplos do modelo do segmento no formato de {@code SecoesDaBase}, sem os marcadores internos de "a escrever". Texto sintético.
 */
class ExemplosDasSecoesTest {

	@Test
	void marcador_com_texto_vira_o_texto_marcador_vazio_some_e_as_pontas_das_linhas_ficam_limpas() {
		assertThat(ExemplosDasSecoes.limpo("- [A JU ESCREVE: procedimento 1]: a partir de R$ [A JU ESCREVE: valor]"))
				.isEqualTo("- procedimento 1: a partir de R$ valor");
		assertThat(ExemplosDasSecoes.limpo("- Endereço: [A JU ESCREVE]\n- Horário: [A JU ESCREVE]")).isEqualTo("- Endereço:\n- Horário:");
		assertThat(ExemplosDasSecoes.limpo("Texto sem marcador, [outro colchete] fica.")).isEqualTo("Texto sem marcador, [outro colchete] fica.");
	}

	@Test
	void so_as_secoes_que_o_modelo_escreve_entram_com_as_chaves_do_painel_na_ordem_da_base() {
		String base = "## Serviços e preços (a partir de)\n- [A JU ESCREVE: corte]: R$ [A JU ESCREVE: valor]\n\n## Endereço e horário\n- Endereço: [A JU ESCREVE]\n\n"
				+ "## Formas de pagamento\nPix e cartão.";
		var saida = new LinkedHashMap<String, String>();
		ExemplosDasSecoes.doModelo(base, saida);
		assertThat(saida.keySet()).containsExactly("servicos", "endereco", "pagamento");
		assertThat(saida.get("servicos")).isEqualTo("- corte: R$ valor");
		assertThat(saida.get("pagamento")).isEqualTo("Pix e cartão.");
	}

	@Test
	void base_vazia_nao_da_exemplo_nenhum() {
		var saida = new LinkedHashMap<String, String>();
		ExemplosDasSecoes.doModelo("", saida);
		assertThat(saida).isEmpty();
	}
}
