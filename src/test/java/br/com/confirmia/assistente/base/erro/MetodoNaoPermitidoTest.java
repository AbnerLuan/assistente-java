package br.com.confirmia.assistente.base.erro;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CAFI1.6: método não permitido dá 405 com {@code {"detail":"Method Not Allowed"}} e o header Allow, pelo caminho normal do Spring. */
class MetodoNaoPermitidoTest extends TesteBase {

	@Test
	void cafi1_6_get_no_login_da_405_com_o_corpo_e_o_allow() throws Exception {
		var r = mvc.perform(MockMvcRequestBuilders.get("/api/auth/login")).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(405);
		assertThat(r.getResponse().getContentAsString()).isEqualTo("{\"detail\":\"Method Not Allowed\"}");
		assertThat(r.getResponse().getContentType()).startsWith("application/json");
		assertThat(r.getResponse().getHeader("Allow")).contains("POST");
	}

	@Test
	void cafi1_6_delete_numa_rota_de_leitura_da_405() throws Exception {
		var r = mvc.perform(MockMvcRequestBuilders.delete("/api/auth/login")).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(405);
		assertThat(r.getResponse().getContentAsString()).isEqualTo("{\"detail\":\"Method Not Allowed\"}");
	}
}
