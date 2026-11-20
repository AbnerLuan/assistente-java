package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CA05.2 / D3 com o PAINEL_MASTER_SECRET igual ao JWT_SECRET (o mesmo valor de {@code assistente.jwt-secret} dos
 * testes): a conferência dá {@code false} em tempo de execução, sem derrubar a subida nem o status. Portado de
 * test_ca09_8_config_invalida_em_execucao_vira_desligado.
 */
@TestPropertySource(properties = {
		"assistente.painel-master-secret=segredo-sintetico-dos-testes-com-mais-de-32-caracteres",
		"assistente.painel-outro-url=https://atendimento.exemplo.test" })
class OutroPainelNoStatusInvalidoTest extends BaseDePainel {

	@Test
	void ca05_2_segredo_igual_ao_jwt_secret_da_false_e_o_status_responde_200() {
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("outro_painel").asBoolean()).isFalse();
		assertThat(texto(r)).doesNotContain("segredo-sintetico");
	}
}
