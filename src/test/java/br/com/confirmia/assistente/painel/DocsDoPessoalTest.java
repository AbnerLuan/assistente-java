package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA05.4 no PESSOAL: o guia é {@code guia.md}; {@code /api/docs/integracao} dá 404 {@code Not Found} antes da sessão (sem
 * token, com token ruim e com sessão), mesmo com o contrato no diretório. Portado de test_spec17_integracao.py.
 */
class DocsDoPessoalTest extends DocsBase {

	private static final String NAO_ENCONTRADO = "Not Found";

	@Test
	void ca05_4_integracao_no_pessoal_da_404_not_found_antes_da_sessao() {
		escreverDoc("contrato-gateway-empresa.md", "# Contrato\n");
		espera(obter("/api/docs/integracao", null), 404, NAO_ENCONTRADO);
		espera(obter("/api/docs/integracao", "lixo"), 404, NAO_ENCONTRADO);
		espera(obter("/api/docs/integracao", tokenDoDono()), 404, NAO_ENCONTRADO);
		espera(obter("/api/docs/integracao", usuario("sem-nada")), 404, NAO_ENCONTRADO);
		espera(obter("/api/docs/integracao", usuario("integrador", Map.of("atendimento_integracao", "editar"))), 404,
				NAO_ENCONTRADO);
	}

	@ParameterizedTest
	@ValueSource(strings = { "POST", "PUT", "DELETE" })
	void ca05_4_integracao_no_pessoal_nao_existe_para_nenhum_metodo(String metodo) {
		assertThat(status(semCorpo(metodo, "/api/docs/integracao", tokenDoDono()))).isIn(404, 405);
	}

	@Test
	void ca05_4_integracao_no_pessoal_sem_o_arquivo_tambem_e_not_found_e_nao_o_texto_do_contrato() {
		var r = obter("/api/docs/integracao", tokenDoDono());
		espera(r, 404, NAO_ENCONTRADO);
		assertThat(texto(r)).doesNotContain("Contrato n");
	}
}
