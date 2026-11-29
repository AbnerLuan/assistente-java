package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CAU3.6 no ATENDIMENTO (spec U, D10): a raiz leva ao app, a saúde tem caminho próprio e os endereços públicos da raiz vão para /admin. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class PortasDoAtendimentoTest extends TesteBase {

	private MvcResult pedir(String uri) throws Exception {
		return mvc.perform(MockMvcRequestBuilders.get(uri)).andReturn();
	}

	@Test
	void cau3_6_raiz_redireciona_302_para_o_app() throws Exception {
		MvcResult r = pedir("/");
		assertThat(status(r)).isEqualTo(302);
		assertThat(r.getResponse().getHeader("Location")).isEqualTo("/admin/");
	}

	@Test
	void cau3_6_saude_devolve_status_ok_sem_token() throws Exception {
		MvcResult r = pedir("/saude");
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"ok\"}");
		assertThat(r.getResponse().getContentType()).isEqualTo("application/json");
	}

	@Test
	void cau3_6_cadastro_login_e_termos_na_raiz_levam_ao_app() throws Exception {
		assertThat(destino("/cadastro")).isEqualTo("/admin/cadastro");
		assertThat(destino("/login")).isEqualTo("/admin/login");
		assertThat(destino("/termos/privacidade")).isEqualTo("/admin/termos/privacidade");
		assertThat(destino("/termos/privacidade/2")).isEqualTo("/admin/termos/privacidade/2");
	}

	@Test
	void cau3_6_a_consulta_acompanha_o_redirect() throws Exception {
		assertThat(destino("/login?motivo=renovar")).isEqualTo("/admin/login?motivo=renovar");
	}

	@Test
	void cau3_6_o_redirect_nunca_sai_do_proprio_dominio() throws Exception {
		// "//x" e "/\x" seriam destinos externos se colados na saída; o destino é sempre /admin/ + o resto
		assertThat(destino("/termos//evil.com")).startsWith("/admin/");
		assertThat(destino("/termos//evil.com")).doesNotStartWith("//");
	}

	private String destino(String uri) throws Exception {
		MvcResult r = pedir(uri);
		assertThat(status(r)).as(uri).isEqualTo(302);
		return r.getResponse().getHeader("Location");
	}
}
