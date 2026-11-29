package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CAU3.6 no PESSOAL: a raiz segue o ping e as portas do ATENDIMENTO não existem. */
class RaizDoPessoalTest extends TesteBase {

	@Test
	void cau3_6_pessoal_raiz_segue_o_ping() throws Exception {
		MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/")).andReturn();
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"ok\"}");
	}

	@Test
	void cau3_6_pessoal_nao_tem_saude_nem_redirects_da_raiz() throws Exception {
		for (String uri : new String[]{"/saude", "/cadastro", "/login", "/termos/privacidade"}) {
			assertThat(status(mvc.perform(MockMvcRequestBuilders.get(uri)).andReturn())).as(uri).isEqualTo(404);
		}
	}
}
