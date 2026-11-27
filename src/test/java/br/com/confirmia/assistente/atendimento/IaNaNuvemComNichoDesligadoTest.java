package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import tools.jackson.databind.JsonNode;

/**
 * CAV.12 e a D1, com a chave {@code assistente.modelo-de-nicho.ativo} desligada (o padrão): mesmo com {@code nicho = 'estetica'} no número o corpo ao provedor é,
 * byte a byte, o do golden, e as duas rotas da fatia respondem 404 (nada é gravado).
 */
@Timeout(240)
class IaNaNuvemComNichoDesligadoTest extends BaseDaNuvem {

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	private JsonNode caso() {
		return Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
	}

	@Test
	void cav12_6_chave_desligada_com_nicho_no_numero_o_corpo_e_identico_ao_golden() {
		JsonNode caso = caso();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString(),
				"nicho", "estetica", "nicho_versao", 1);
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		JsonNode corpo = PonteDasFalsas.nuvemPedidos().getFirst().json();
		assertThat(Oraculo12b.JSON.writeValueAsString(corpo)).isEqualTo(Oraculo12b.JSON.writeValueAsString(caso.get("parametros")));
		assertThat(corpo.toString()).doesNotContain("regras_do_nicho");
	}

	@Test
	void cav12_7_chave_desligada_as_duas_rotas_respondem_404_e_nada_e_gravado() {
		var lista = chamar(MockMvcRequestBuilders.get("/api/atendimento/nichos").header("Authorization", "Bearer " + tokenDoDono()));
		assertThat(status(lista)).isEqualTo(404);
		var aplicar = chamar(MockMvcRequestBuilders.post("/api/atendimento/numeros/" + numA + "/modelo").header("Authorization", "Bearer " + tokenDoDono())
				.contentType("application/json").content("{\"nicho\":\"estetica\"}"));
		assertThat(status(aplicar)).isEqualTo(404);
		assertThat(jdbc.sql("SELECT nicho FROM atendimento_config WHERE numero_id = ?").param(numA).query(String.class).optional().orElse(null)).isNull();
	}
}
