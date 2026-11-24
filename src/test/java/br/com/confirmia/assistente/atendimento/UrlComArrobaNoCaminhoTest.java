package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor.ErroConfiguracao;

/**
 * QA da 13b (CA13.27): '@' sem codificar no caminho ou caractere reservado sem codificar na credencial derrubam a subida sem ecoar a
 * URL, o host, o caminho nem pedaço da credencial; a versão com %40 é aceita. Sem Spring: é a função da subida.
 */
class UrlComArrobaNoCaminhoTest {

	private static Arguments caso(String url, List<String> inteiros, List<String> semPedaco) {
		return Arguments.of(url, inteiros, semPedaco);
	}

	static Stream<Arguments> arrobaRecusada() {
		return Stream.of(
				caso("https://ia.empresa.invalid/base/@foo", List.of("/base/@foo"), List.of("ia.empresa.invalid", "@foo")),
				caso("https://ia.empresa.invalid/users/joao@corp", List.of("/users/joao@corp"), List.of("ia.empresa.invalid", "joao@corp")),
				caso("https://ia.empresa.invalid/api/@empresa/v2", List.of("/api/@empresa/v2"), List.of("ia.empresa.invalid", "@empresa")),
				caso("https://ia.empresa.invalid:8443/@", List.of("ia.empresa.invalid:8443/@"), List.of("ia.empresa.invalid")),
				caso("https://ia.empresa.invalid/x@[abc", List.of("/x@[abc"), List.of("ia.empresa.invalid", "x@[abc")),
				caso("https://ia.empresa.invalid/x@a]b", List.of("/x@a]b"), List.of("ia.empresa.invalid", "x@a]b")),
				caso("https://ia.empresa.invalid/x@]b", List.of("/x@]b"), List.of("ia.empresa.invalid")),
				caso("https://ia.empresa.invalid/v1/a@b.com", List.of("/v1/a@b.com"), List.of("ia.empresa.invalid", "a@b.com")),
				caso("https://joao:2024/segredo@ia.empresa.com.br", List.of("2024/segredo"), List.of("joao", "2024", "segredo", "ia.empresa.com.br")),
				caso("https://joao:/segredo@host.invalid", List.of("host.invalid", "/segredo@host"), List.of("joao", "segredo")),
				caso("https://tokenusuario/parte2@host.invalid", List.of("parte2", "host.invalid"), List.of()),
				caso("https://u:p@host.invalid/users/a@b", List.of("u:p", "host.invalid", "/users/a@b", "a@b"), List.of("users/a")),
				caso("https://joao:se/nha-URL-123@ia.empresa.invalid", List.of("joao", "se/nha-URL-123"), List.of("joao", "se/nha-URL-123")),
				caso("https://joao:se#nha-URL-123@ia.empresa.invalid", List.of("joao", "se#nha-URL-123"), List.of("joao", "se#nha-URL-123")),
				caso("https://joao:p@ss@ia.empresa.invalid", List.of("joao", "p@ss"), List.of("joao", "p@ss")),
				caso("https://integra:p@ss/w?rd#X@ia.empresa.invalid/base", List.of("integra", "p@ss/w?rd#X"), List.of("integra", "p@ss/w?rd#X")),
				caso("https://joãozinho:sênha😀/x@ia.empresa.invalid", List.of("joãozinho", "sênha😀/x"), List.of("joãozinho", "sênha😀/x")));
	}

	// port: test_spec17_integracao.py::test_v1_url_sem_credencial_com_arroba_no_caminho / test_v1_chamar_nunca_levanta_com_arroba_fora_da_credencial / test_v2_arroba_fora_da_credencial_funciona / test_v2_url_com_arroba_no_caminho_nao_chega_ao_painel / test_ca17_2_senha_da_url_com_caractere_reservado_sem_codificar_nao_vaza / test_v1_subida_recusa_credencial_cortada_na_barra
	@ParameterizedTest(name = "#{index} {0}")
	@MethodSource("arrobaRecusada")
	void ca13_27_qa_a_subida_recusa_orientando_a_codificar_sem_ecoar_a_url_nem_pedaco_da_credencial(String url, List<String> inteiros,
			List<String> semPedaco) {
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.lerUrl(url)).isInstanceOf(ErroConfiguracao.class).satisfies(erro -> {
			String m = erro.getMessage();
			assertThat(m).contains("ATENDIMENTO_LLM_URL").contains("%");
			assertThat(m).doesNotContain(url);
			for (String s : inteiros) {
				assertThat(m).as(s).doesNotContain(s);
			}
			for (String s : semPedaco) {
				for (int i = 0; i + 4 <= s.length(); i++) {
					assertThat(m).as("pedaço " + s.substring(i, i + 4)).doesNotContain(s.substring(i, i + 4));
				}
			}
		});
	}

	// port: test_spec17_integracao.py::test_v1_arroba_codificada_no_caminho_aceita / test_ca17_2_credencial_bem_formada_continua_aceita / test_ca17_2_interrogacao_e_cerquilha_codificadas_na_credencial_continuam_aceitas
	@ParameterizedTest
	@ValueSource(strings = {"https://ia.empresa.invalid/base/%40foo", "https://ia.empresa.invalid/users/joao%40corp",
			"https://ia.empresa.invalid/api/%40empresa/v2",
			"https://ia.empresa.invalid:8443/%40", "https://ia.empresa.invalid/v1/a%40b.com", "https://joao:@ia.empresa.invalid",
			"https://:senha-so@ia.empresa.invalid", "https://joao:se%2Fnha@ia.empresa.invalid:8443", "https://usuario:s%3Fnh%23a@ia.empresa.invalid/b"})
	void ca13_27_qa_a_versao_codificada_e_a_credencial_bem_formada_sao_aceitas(String url) {
		assertThat(LeituraDaConfigDaEmpresa.lerUrl(url)).isEqualTo(url);
	}

	@Test
	void ca13_27_qa_a_barra_final_sai_e_o_vazio_e_o_nulo_desligam() {
		assertThat(LeituraDaConfigDaEmpresa.lerUrl("https://ia.empresa.invalid/base/")).isEqualTo("https://ia.empresa.invalid/base");
		assertThat(LeituraDaConfigDaEmpresa.lerUrl("   ")).isEmpty();
		assertThat(LeituraDaConfigDaEmpresa.lerUrl(null)).isEmpty();
	}
}
