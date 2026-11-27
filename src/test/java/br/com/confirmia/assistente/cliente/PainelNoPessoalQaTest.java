package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * QA adversarial (spec P, D3, D19): no PESSOAL, mesmo com a chave ligada, as rotas {@code /api/cliente/*} não existem (404 de rota que não existe, também para o dono), nenhum bean do
 * módulo {@code cliente} sobe, e o {@code /api/eu} e o {@code /api/status} de lá não ganham campo novo.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class PainelNoPessoalQaTest extends TesteBase {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void cap1_no_pessoal_as_rotas_novas_dao_404_ate_para_o_dono() {
		for (String url : new String[]{"/api/cliente/painel", "/api/cliente/inicio", "/api/cliente/inicio?dias=7"}) {
			var r = chamar(pedido(url, tokenDoDono()));
			assertThat(status(r)).as(url).isEqualTo(404);
			assertThat(texto(r)).as(url).isEqualTo("{\"detail\":\"Not Found\"}");
		}
	}

	@Test
	void cap1_no_pessoal_nenhum_bean_do_modulo_cliente_sobe_nem_com_a_chave_ligada() {
		for (String nome : contexto.getBeanDefinitionNames()) {
			Class<?> tipo = contexto.getType(nome);
			assertThat(tipo == null ? "" : tipo.getPackageName()).as(nome).isNotEqualTo("br.com.confirmia.assistente.cliente");
		}
	}

	@Test
	void cap1_no_pessoal_o_eu_nao_ganha_campo_do_painel_do_cliente() {
		var eu = corpo(chamar(pedido("/api/eu", tokenDoDono())));
		assertThat(eu.toString()).doesNotContain("modo").doesNotContain("suporte").doesNotContain("menu");
	}
}
