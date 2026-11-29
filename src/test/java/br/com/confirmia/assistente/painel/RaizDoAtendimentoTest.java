package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CA18.2 no perfil ATENDIMENTO: o redirect de {@code /admin} vale nos dois perfis (D3). O {@code GET /} do ATENDIMENTO mudou na spec U3: {@link PortasDoAtendimentoTest}. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class RaizDoAtendimentoTest extends TesteBase {

	@Test
	void ca18_2_admin_no_atendimento_redireciona_307() throws Exception {
		MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/admin")).andReturn();
		assertThat(status(r)).isEqualTo(307);
		assertThat(r.getResponse().getHeader("Location")).isEqualTo("/admin/");
	}
}
