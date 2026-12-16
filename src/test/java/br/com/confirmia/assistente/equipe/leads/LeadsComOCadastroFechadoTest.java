package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Spec LD, LD2, CALD.9: a rota do lead não depende de {@code assistente.conta.cadastro-aberto}: com o cadastro fechado ela segue funcionando. */
@TestPropertySource(properties = "assistente.conta.cadastro-aberto=false")
class LeadsComOCadastroFechadoTest extends BaseDosLeads {

	@Test
	void cald9_com_o_cadastro_fechado_a_rota_de_lead_continua_funcionando() {
		assertThat(status(postDeIp("/api/conta/cadastro", cadastro("a@clinica.com.br"), "203.0.113.7"))).as("o cadastro está fechado").isEqualTo(404);
		var r = enviarLead(lead());
		assertThat(status(r)).as(texto(r)).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(1);
	}
}
