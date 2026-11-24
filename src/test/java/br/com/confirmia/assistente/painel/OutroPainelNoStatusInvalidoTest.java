package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.base.config.Segredos;

/**
 * CA05.2 / D3 com o PAINEL_MASTER_SECRET igual ao JWT_SECRET: a conferência dá {@code false} em tempo de execução, sem
 * derrubar o status. Portado de test_ca09_8_config_invalida_em_execucao_vira_desligado. Desde a spec 09 (D10) a mesma
 * configuração presente na SUBIDA derruba o contexto; por isso a configuração entra em execução, por spy de Segredos.
 */
class OutroPainelNoStatusInvalidoTest extends BaseDePainel {

	@MockitoSpyBean
	private Segredos segredos;

	@Test
	void ca05_2_segredo_igual_ao_jwt_secret_da_false_e_o_status_responde_200() {
		doReturn(segredos.jwtSecret()).when(segredos).painelMasterSecret();
		doReturn("https://atendimento.exemplo.test").when(segredos).painelOutroUrl();
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("outro_painel").asBoolean()).isFalse();
		assertThat(texto(r)).doesNotContain("segredo-sintetico");
	}
}
