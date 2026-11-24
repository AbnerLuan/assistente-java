package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CA01.7: comportamento do FastAPI nas formas de rota fora do contrato. */
class RotaDeLogsTest extends TesteBase {

	@Test
	void ca01_7_barra_final_redireciona_307_para_api_logs() {
		var r = chamar(pedido("/api/logs/", tokenDoDono()));
		assertThat(status(r)).isEqualTo(307);
		assertThat(r.getResponse().getHeader("Location")).endsWith("/api/logs");
	}

	@Test
	void ca01_7_post_em_api_logs_da_405_method_not_allowed() {
		var r = chamar(MockMvcRequestBuilders.post("/api/logs").header("Authorization", "Bearer " + tokenDoDono()));
		assertThat(status(r)).isEqualTo(405);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("Method Not Allowed");
	}

	@Test
	void ca01_7_post_em_origens_da_405() {
		var r = chamar(MockMvcRequestBuilders.post("/api/logs/origens").header("Authorization", "Bearer " + tokenDoDono()));
		assertThat(status(r)).isEqualTo(405);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("Method Not Allowed");
	}

	@Test
	void ca01_7_405_nao_grava_auditoria() {
		chamar(MockMvcRequestBuilders.post("/api/logs").header("Authorization", "Bearer " + tokenDoDono()));
		assertThat(auditorias()).isEmpty();
	}
}
