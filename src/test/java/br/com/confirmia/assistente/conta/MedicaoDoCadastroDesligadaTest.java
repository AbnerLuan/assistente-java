package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** Spec medicao-do-cadastro, CAM.7: sem a chave, a config pública fica como antes (as três chaves). */
class MedicaoDoCadastroDesligadaTest extends BaseDaConta {
	@Test
	void cam7_a_config_publica_nao_ganha_a_chave_medicao() {
		var r = obter("/api/conta/config", null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).propertyNames()).containsExactly("cadastro_aberto", "google", "email", "empresa");
	}
}
