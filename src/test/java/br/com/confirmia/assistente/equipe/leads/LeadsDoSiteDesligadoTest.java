package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Spec LD, LD2, CALD.9: com {@code assistente.site.leads-ligado=false} a rota não existe ({@code 404}). */
@TestPropertySource(properties = "assistente.site.leads-ligado=false")
class LeadsDoSiteDesligadoTest extends BaseDosLeads {

	@Test
	void cald9_com_a_chave_desligada_a_rota_responde_404_e_nada_grava() {
		var r = enviarLead(lead());
		assertThat(status(r)).isEqualTo(404);
		assertThat(totalDeLeads()).isZero();
	}
}
