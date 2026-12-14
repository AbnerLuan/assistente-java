package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;
import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** Spec CN, CN2: {@code GET /api/conta/config}, público e sem sessão, traz o bloco {@code empresa} (razão social, CNPJ, endereço e e-mail), sem nenhum dado pessoal. */
class IdentificacaoDaEmpresaNaConfigTest extends BaseDaConta {

	@Test
	void cn2_a_config_publica_traz_a_identificacao_da_empresa() {
		var r = obter("/api/conta/config", null);
		assertThat(status(r)).isEqualTo(200);
		var empresa = corpo(r).get("empresa");
		assertThat(empresa.propertyNames()).containsExactly("razao_social", "cnpj", "endereco", "email");
		assertThat(empresa.get("razao_social").asString()).isEqualTo(DadosDaEmpresa.PADRAO.razaoSocial());
		assertThat(empresa.get("cnpj").asString()).isEqualTo("70.626.908/0001-90");
		assertThat(empresa.get("endereco").asString()).isEqualTo("Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR");
		assertThat(empresa.get("email").asString()).isEqualTo("contato@deuretorno.com.br");
	}
}
