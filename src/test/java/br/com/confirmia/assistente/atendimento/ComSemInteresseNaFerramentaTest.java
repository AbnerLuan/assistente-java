package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import tools.jackson.databind.JsonNode;

/** CAV.1 (o outro lado): com a chave ligada o schema de {@code decidir} ganha {@code sem_interesse} e, fora isso, o corpo é o do golden. */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(240)
class ComSemInteresseNaFerramentaTest extends BaseDaNuvem {

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	@Test
	void cav1_1_chave_ligada_so_acrescenta_o_campo_sem_interesse_boolean_opcional_e_o_resto_do_corpo_e_o_golden() {
		JsonNode caso = Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		JsonNode corpo = PonteDasFalsas.nuvemPedidos().getFirst().json();
		JsonNode decidir = null;
		for (JsonNode ferramenta : corpo.path("tools")) {
			if ("decidir".equals(ferramenta.path("name").asString())) {
				decidir = ferramenta;
			}
		}
		assertThat(decidir).isNotNull();
		JsonNode campo = decidir.path("input_schema").path("properties").path("sem_interesse");
		assertThat(campo.path("type").asString()).isEqualTo("boolean");
		assertThat(decidir.path("input_schema").path("required").toString()).as("opcional: nunca obrigatório").doesNotContain("sem_interesse");
		assertThat(Oraculo12b.JSON.writeValueAsString(CorpoDaIaDaRetomadaTest.semOCampo(corpo)))
				.isEqualTo(Oraculo12b.JSON.writeValueAsString(caso.get("parametros")));
	}
}
