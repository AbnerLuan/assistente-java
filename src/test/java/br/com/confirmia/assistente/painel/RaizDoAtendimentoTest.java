package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CA18.1 e CA18.2 no perfil ATENDIMENTO: o {@code GET /} e o redirect de {@code /admin} valem nos dois perfis (D1, D3). */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class RaizDoAtendimentoTest extends TesteBase {

	@Test
	void ca18_1_get_raiz_sem_token_no_atendimento_devolve_status_ok() throws Exception {
		MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/")).andReturn();
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"ok\"}");
		assertThat(r.getResponse().getContentType()).isEqualTo("application/json");
	}

	@Test
	void ca18_2_admin_no_atendimento_redireciona_307() throws Exception {
		MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/admin")).andReturn();
		assertThat(status(r)).isEqualTo(307);
		assertThat(r.getResponse().getHeader("Location")).isEqualTo("/admin/");
	}
}
