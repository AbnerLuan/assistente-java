package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** Spec C, C4, D16, CAC.24: com a chave ligada mas sem o client id e o segredo do Google na instalação, a função não existe (404 e {@code google: false}). */
@TestPropertySource(properties = "assistente.conta.google.ativo=true")
class GoogleSemCredenciaisTest extends BaseDaConta {

	@Test
	void cac24_ligada_sem_credenciais_as_rotas_dao_404_e_a_config_diz_google_falso() {
		assertThat(status(obter("/api/conta/google/inicio", null))).isEqualTo(404);
		assertThat(status(obter("/api/conta/google/retorno?code=x&state=y", null))).isEqualTo(404);
		assertThat(status(enviar("POST", "/api/conta/google/trocar", null, json("codigo", "A".repeat(43))))).isEqualTo(404);
		assertThat(corpo(obter("/api/conta/config", null)).get("google").asBoolean()).isFalse();
	}
}
