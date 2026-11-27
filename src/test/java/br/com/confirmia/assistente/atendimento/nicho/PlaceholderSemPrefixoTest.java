package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/**
 * Achado do code-review (VE, D10): o marcador não precisa começar por "A ". O modelo do fixture {@code nichos-valor-solto} traz {@code R$ [valor]} na base;
 * a aplicação é recusada (422 modelo_incompleto) e nada é gravado.
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.retomada.ativo=true",
		"assistente.modelo-de-nicho.local=classpath*:nichos-valor-solto"})
@Timeout(300)
class PlaceholderSemPrefixoTest extends BaseDoNicho {

	@BeforeEach
	void preparar() {
		numeroComoNovo(numA);
	}

	@Test
	void VE_anti_placeholder_R_cifrao_colchete_valor_na_base_e_422_modelo_incompleto_e_nao_grava_nada() {
		var r = aplicar(numA, "{\"nicho\":\"estetica\"}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(json(r).path("detail").asString()).isEqualTo("modelo_incompleto: ia_base");
		var linha = linhaDaConfig(numA);
		assertThat(linha.get("nicho")).isNull();
		assertThat(linha.get("ia_base")).isNull();
		assertThat(linha.get("ia_instrucoes")).isNull();
	}

	@Test
	void VE_anti_placeholder_com_a_base_da_clinica_ja_preenchida_o_colchete_do_modelo_nao_e_checado() {
		config(numA, "ia_base", "Base da clínica.");
		var r = aplicar(numA, "{\"nicho\":\"estetica\"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(linhaDaConfig(numA).get("ia_base")).isEqualTo("Base da clínica.");
	}
}
