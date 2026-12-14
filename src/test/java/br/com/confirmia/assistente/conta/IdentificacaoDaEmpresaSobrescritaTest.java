package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.email.Molde;
import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;
import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** Spec CN, CN2: os dados podem ser trocados pela configuração (variável de ambiente), e a troca chega à tela, à situação e ao rodapé dos e-mails, todos da mesma fonte. */
@TestPropertySource(properties = {"assistente.empresa.cnpj=11.222.333/0001-81", "assistente.empresa.email=fale@outra.exemplo",
		"assistente.empresa.cidade=Ponta Grossa/PR"})
@DirtiesContext
class IdentificacaoDaEmpresaSobrescritaTest extends BaseDaConta {

	@AfterAll
	static void voltarOPadrao() {
		// O molde dos e-mails é estático e os outros contextos ficam em cache (não sobem de novo): o próximo teste não pode herdar esta troca
		Molde.voltarAoPadrao();
	}

	@Test
	void cn2_a_troca_pela_configuracao_chega_a_tela_e_ao_email() {
		var empresa = corpo(obter("/api/conta/config", null)).get("empresa");
		assertThat(empresa.get("cnpj").asString()).isEqualTo("11.222.333/0001-81");
		assertThat(empresa.get("email").asString()).isEqualTo("fale@outra.exemplo");
		assertThat(empresa.get("razao_social").asString()).isEqualTo(DadosDaEmpresa.PADRAO.razaoSocial());
		var html = ModelosDeEmail.cadastroRecusado("a@b.exemplo", "Ana", "k").html();
		assertThat(html).contains("CNPJ 11.222.333/0001-81 · Ponta Grossa/PR").contains("fale@outra.exemplo").doesNotContain("contato@deuretorno.com.br");
	}
}
