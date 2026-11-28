package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/**
 * Spec C, C4, D16, CAC.24: com {@code assistente.conta.google.ativo = false} (o padrão) as três rotas do Google dão 404, antes de ler o corpo, e {@code GET /api/conta/config} diz
 * {@code google: false}; nenhum cookie nem linha no banco.
 */
class GoogleDesligadoTest extends BaseDaConta {

	@Test
	void cac24_as_tres_rotas_dao_404_e_a_config_diz_google_falso() {
		var inicio = obter("/api/conta/google/inicio", null);
		assertThat(status(inicio)).isEqualTo(404);
		assertThat(inicio.getResponse().getHeaders("Set-Cookie")).isEmpty();
		assertThat(status(obter("/api/conta/google/retorno?code=x&state=y", null))).isEqualTo(404);
		var troca = enviar("POST", "/api/conta/google/trocar", null, json("codigo", "A".repeat(43)));
		assertThat(status(troca)).isEqualTo(404);
		assertThat(detalhe(troca)).isEqualTo("Not Found");
		// nem o corpo é lido: lixo também é 404, não 422
		assertThat(status(enviar("POST", "/api/conta/google/trocar", null, "{"))).isEqualTo(404);
		var config = obter("/api/conta/config", null);
		assertThat(status(config)).isEqualTo(200);
		assertThat(corpo(config).get("google").asBoolean()).isFalse();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isZero();
	}
}
