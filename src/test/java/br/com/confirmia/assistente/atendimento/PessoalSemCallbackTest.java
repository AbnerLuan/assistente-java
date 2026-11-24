package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.canal.BaseDoTratador;

/** CA13.19 e CA13.23 no PESSOAL: {@code /gateway/retorno} dá 404 {@code {"detail": "Not Found"}} em qualquer método, mesmo com o token e com valores inválidos nas variáveis. */
@TestPropertySource(properties = {"teste.ambiente.ATENDIMENTO_LLM_MODO=xyz", "teste.ambiente.ATENDIMENTO_LLM_URL=ftp://x"})
@Import(BaseDaEmpresa.Duplos13a.class)
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class PessoalSemCallbackTest extends BaseDoTratador {

	// port: test_spec28_gateway.py::test_ca28_7_pessoal_nao_tem_a_rota, test_spec28b_bearer.py::test_ca28b_5_pessoal_nao_tem_a_rota, test_ca28_19_pessoal_404
	@Test
	void ca13_19_no_pessoal_qualquer_metodo_em_gateway_retorno_da_404() throws Exception {
		for (String caminho : new String[]{"/gateway/retorno", "/gateway/retorno/"}) {
			for (var metodo : org.springframework.http.HttpMethod.values()) {
				if (metodo == org.springframework.http.HttpMethod.TRACE || metodo == org.springframework.http.HttpMethod.OPTIONS) {
					continue;
				}
				var r = mvc
						.perform(MockMvcRequestBuilders.request(metodo, caminho).header("Authorization", "Bearer " + GatewayFalso.RETORNO_TOKEN).content("{}"))
						.andReturn();
				assertThat(r.getResponse().getStatus()).as(metodo + " " + caminho).isEqualTo(404);
				if (metodo != org.springframework.http.HttpMethod.HEAD) {
					assertThat(r.getResponse().getContentAsString()).isEqualTo("{\"detail\":\"Not Found\"}");
				}
			}
		}
	}
}
