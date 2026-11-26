package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * CAV.1 (a ferramenta da IA): com a chave desligada o corpo que vai ao provedor é, byte a byte, o do golden do Python (o mesmo caso da
 * {@code NuvemTest}); com a chave ligada o único acréscimo é o campo opcional {@code sem_interesse} no schema de {@code decidir}.
 */
@Timeout(240)
class CorpoDaIaDaRetomadaTest extends BaseDaNuvem {

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	private JsonNode caso() {
		return Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
	}

	private JsonNode pedidoDoCaso() {
		JsonNode caso = caso();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(1);
		return pedidos.getFirst().json();
	}

	@Test
	void cav1_1_chave_desligada_o_corpo_ao_provedor_e_identico_ao_golden_e_sem_sem_interesse() {
		JsonNode corpo = pedidoDoCaso();
		assertThat(Oraculo12b.JSON.writeValueAsString(corpo)).isEqualTo(Oraculo12b.JSON.writeValueAsString(caso().get("parametros")));
		assertThat(corpo.toString()).doesNotContain("sem_interesse");
	}

	/** O contrato do outro lado, na classe com a chave ligada (própria, no arquivo de baixo): ver {@link ComSemInteresseNaFerramentaTest}. */
	static ObjectNode semOCampo(JsonNode corpo) {
		ObjectNode copia = (ObjectNode) corpo.deepCopy();
		for (JsonNode ferramenta : copia.path("tools")) {
			JsonNode propriedades = ferramenta.path("input_schema").path("properties");
			if (propriedades instanceof ObjectNode objeto) {
				objeto.remove("sem_interesse");
			}
		}
		return copia;
	}
}
