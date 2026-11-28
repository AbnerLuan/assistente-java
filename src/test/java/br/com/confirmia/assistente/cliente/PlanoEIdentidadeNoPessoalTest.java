package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CAP.1 (spec P, D3, D19) na P3: no PESSOAL, mesmo com a chave ligada, as quatro rotas novas não existem (404, também para o dono). */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class PlanoEIdentidadeNoPessoalTest extends TesteBase {

	@Test
	void cap1_no_pessoal_uso_e_identidade_dao_404_ate_para_o_dono() {
		for (String url : new String[]{"/api/cliente/uso", "/api/cliente/identidade", "/api/cliente/identidade/logo"}) {
			var r = chamar(pedido(url, tokenDoDono()));
			assertThat(status(r)).as(url).isEqualTo(404);
			assertThat(texto(r)).as(url).isEqualTo("{\"detail\":\"Not Found\"}");
		}
	}
}
