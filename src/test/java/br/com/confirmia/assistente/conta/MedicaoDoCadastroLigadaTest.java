package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** Spec medicao-do-cadastro, CAM.7: ligada e completa, a config pública traz o bloco {@code medicao}. */
@TestPropertySource(properties = {"assistente.medicao.umami.ativo=true", "assistente.medicao.umami.script-src=https://metricas.exemplo.com/script.js",
		"assistente.medicao.umami.website-id=" + "0b9c7a52-1f3e-4d6a-8c2b-5e7d9f1a3b40", "assistente.medicao.meta-pixel.ativo=true",
		"assistente.medicao.meta-pixel.id=123456789012345"})
class MedicaoDoCadastroLigadaTest extends BaseDaConta {
	@Test
	void cam7_ligada_a_config_publica_traz_so_o_que_o_navegador_precisa() {
		var r = obter("/api/conta/config", null);
		assertThat(status(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.propertyNames()).containsExactly("cadastro_aberto", "google", "email", "medicao", "empresa");
		var medicao = corpo.get("medicao");
		assertThat(medicao.propertyNames()).containsExactly("umami", "meta_pixel");
		assertThat(medicao.get("umami").get("script_url").asString()).isEqualTo("https://metricas.exemplo.com/script.js");
		assertThat(medicao.get("umami").get("website_id").asString()).isEqualTo("0b9c7a52-1f3e-4d6a-8c2b-5e7d9f1a3b40");
		assertThat(medicao.get("meta_pixel").get("id").asString()).isEqualTo("123456789012345");
	}
}