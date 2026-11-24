package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.painel.AnthropicFalsa.Modelo;

/** CA27.6: {@code GET /api/opcoes} devolve {@link OpcoesSaida} com as mesmas chaves e a mesma forma de antes. */
class OpcoesSaidaTest extends BaseDePainel {

	@Test
	void ca27_6_a_rota_devolve_opcoes_saida_com_modelos_id_nome_e_as_tres_chaves_de_antes() throws Exception {
		var metodo = OpcoesController.class.getDeclaredMethod("opcoes");
		assertThat(metodo.getReturnType()).isEqualTo(OpcoesSaida.class);
		anthropic.modelos(new Modelo("m1", "Um"), new Modelo("m2", null));
		var r = obter("/api/opcoes", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var o = corpo(r);
		assertThat(chaves(o)).containsExactly("modelos", "ferramentas", "tipos_destino");
		assertThat(o.get("modelos").size()).isEqualTo(2);
		for (var m : o.get("modelos")) {
			assertThat(chaves(m)).containsExactly("id", "nome");
		}
		assertThat(o.get("modelos").get(1).get("nome").asString()).isEqualTo("m2");
		assertThat(o.get("ferramentas").isArray()).isTrue();
		assertThat(textos(o.get("tipos_destino"))).containsExactly("AGENTE", "SERVICO");
	}

	@Test
	void ca27_6_em_falha_da_anthropic_os_modelos_sao_a_reserva_no_mesmo_formato() {
		anthropic.falhar("500");
		var o = corpo(obter("/api/opcoes", tokenDoDono()));
		assertThat(o.get("modelos").size()).isEqualTo(5);
		assertThat(chaves(o.get("modelos").get(0))).containsExactly("id", "nome");
		assertThat(o.get("modelos").get(0).get("id").asString()).isEqualTo("claude-sonnet-5");
	}
}
