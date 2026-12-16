package br.com.confirmia.assistente.dados;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;
import br.com.confirmia.assistente.base.teste.CepFalso;

/** Spec AS2, CAAS2.7: o pendente que grava ficha parcial não ganha conta; a aprovação cria a conta com o e-mail do formulário. */
class ContaNaAprovacaoAs2Test extends BaseDaAtivacao {

	static final CepFalso CEP = new CepFalso();

	@DynamicPropertySource
	static void cep(DynamicPropertyRegistry registro) {
		registro.add("assistente.cep.url", CEP::urlBase);
	}

	@Test
	void caas2_7_pendente_com_ficha_parcial_nao_ganha_conta_e_a_aprovacao_deixa_a_conta_com_o_email_do_formulario() {
		var p = novoPendente("ana.souza@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		var salvo = enviar("PUT", "/api/conta/dados-cadastrais", p.sessao(), json("nome_legal", "Parcial Ltda", "documento", "11222333000181"));
		assertThat(status(salvo)).as(texto(salvo)).isEqualTo(200);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.conta WHERE cliente_id = ?", p.clienteId()))
				.as("ficha sem e-mail fiscal, sem conta").isZero();
		garantirOPlanoDaAprovacao();
		assertThat(status(aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
		assertThat(linhasNaCamada("SELECT email_cobranca FROM equipe.conta WHERE cliente_id = ?", p.clienteId()).getFirst()).containsEntry("email_cobranca",
				"ana.souza@clinica.com.br");
	}
}
