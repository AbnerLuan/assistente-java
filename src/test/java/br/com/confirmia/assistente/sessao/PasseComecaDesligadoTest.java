package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.painel.BaseDePainel;

/**
 * CA09.11 (o profile test começa desligado, sem nenhuma configuração do outro painel) e o gancho do CA09.3: sem o recurso
 * ligado a rota não existe para ninguém. Não estende a {@link PasseBase}, que liga o recurso a cada teste.
 */
class PasseComecaDesligadoTest extends BaseDePainel {

	@Test
	void ca09_11_o_profile_test_comeca_desligado() {
		// port: test_spec09_passe.py::test_ca09_8_conftest_comeca_desligado (adaptado)
		assertThat(ambiente.getProperty("assistente.painel-master-secret", "")).isEmpty();
		assertThat(ambiente.getProperty("assistente.painel-outro-url", "")).isEmpty();
		var s = obter("/api/status", tokenDoDono());
		assertThat(corpo(s).get("outro_painel").asBoolean()).isFalse();
		assertThat(status(semCorpo("POST", "/api/auth/passe", tokenDoDono()))).isEqualTo(404);
		assertThat(status(json("POST", "/api/auth/passe/trocar", null, mapa("passe", "x")))).isEqualTo(404);
	}
}
