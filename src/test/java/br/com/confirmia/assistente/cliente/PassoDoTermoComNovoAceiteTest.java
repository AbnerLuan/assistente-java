package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAW4.3 e CAW4.4 (spec W, W4), o passo "termo" do Início quando a versão vigente (2) exige novo aceite: quem aceitou só a 1 volta a ter o passo pendente; quem nunca aceitou também.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.conta.termos.manifesto=classpath:termos-w4-exige/manifesto.json"})
class PassoDoTermoComNovoAceiteTest extends BaseDoPainelDoCliente {

	private String responsavel;

	@BeforeEach
	void semear() {
		responsavel = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("cliente_config", "editar", "numeros", "editar", "atendimento_exclusao", "editar"));
	}

	private String passos() {
		return corpo(painelComo(responsavel)).get("primeiros_passos").toString();
	}

	private static void aceitar(String versao) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '" + versao
						+ "', 'x', now(), 'manual')");
	}

	@Test
	void caw4_4_quem_nunca_aceitou_tem_o_passo_pendente() {
		assertThat(passos()).contains("{\"passo\":\"termo\",\"feito\":false}");
	}

	@Test
	void caw4_3_aceitou_a_anterior_e_a_vigente_exige_novo_aceite_o_passo_esta_pendente() {
		aceitar("1");
		assertThat(passos()).contains("{\"passo\":\"termo\",\"feito\":false}");
	}

	@Test
	void aceitou_a_vigente_o_passo_esta_feito() {
		aceitar("1");
		aceitar("2");
		assertThat(passos()).contains("{\"passo\":\"termo\",\"feito\":true}");
	}
}
