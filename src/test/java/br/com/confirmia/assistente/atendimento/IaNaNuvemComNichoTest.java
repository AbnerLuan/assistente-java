package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.atendimento.nicho.ModelosDeNicho;
import tools.jackson.databind.JsonNode;

/**
 * CAV.12 (D11): com o nicho no número e a chave ligada, o {@code system} do pedido à Anthropic é as regras fixas, {@code <regras_do_nicho>} (com o texto de
 * {@code regras.md}, e com o cache de prompt), {@code <instrucoes_da_empresa>} e a base. Mesmo com {@code ia_instrucoes} apagado pela clínica as regras ficam.
 * Sem nicho, o corpo é o do golden de hoje, byte a byte (a chave desligada está em {@link IaNaNuvemComNichoDesligadoTest}).
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(240)
class IaNaNuvemComNichoTest extends BaseDaNuvem {

	@org.springframework.beans.factory.annotation.Autowired
	private ModelosDeNicho modelos;

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	private JsonNode caso() {
		return Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals("integracao_base")).findFirst().orElseThrow();
	}

	private JsonNode pedido(Object... extras) {
		JsonNode caso = caso();
		config(numA, "modo", "sombra", "ia_instrucoes", caso.get("config").get("ia_instrucoes").asString(), "ia_base",
				caso.get("config").get("ia_base").asString());
		if (extras.length > 0) {
			config(numA, extras);
		}
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(1);
		return pedidos.getFirst().json();
	}

	private String regras() {
		return modelos.modelo("estetica").orElseThrow().regras();
	}

	@Test
	void cav12_1_com_nicho_e_chave_ligada_as_regras_entram_antes_das_instrucoes_com_cache() {
		JsonNode system = pedido("nicho", "estetica", "nicho_versao", 1).path("system");
		assertThat(system).hasSize(4);
		assertThat(system.get(0).path("text").asString()).isEqualTo(IaNaNuvem.REGRAS);
		String bloco = system.get(1).path("text").asString();
		assertThat(bloco).startsWith("<regras_do_nicho>").endsWith("</regras_do_nicho>").contains(regras()).contains("valem acima");
		assertThat(system.get(1).path("cache_control").path("type").asString()).isEqualTo("ephemeral");
		assertThat(system.get(2).path("text").asString()).startsWith("<instrucoes_da_empresa>");
		assertThat(system.get(3).path("text").asString()).startsWith("<base_de_conhecimento>");
	}

	@Test
	void cav12_2_com_as_instrucoes_apagadas_pela_clinica_as_regras_continuam() {
		JsonNode corpo = pedido("nicho", "estetica", "nicho_versao", 1, "ia_instrucoes", null);
		JsonNode system = corpo.path("system");
		assertThat(system).hasSize(4);
		assertThat(system.get(1).path("text").asString()).contains(regras());
		assertThat(system.get(2).path("text").asString()).contains(IaNaNuvem.SEM_INSTRUCOES);
	}

	@Test
	void cav12_3_sem_nicho_com_a_chave_ligada_o_corpo_e_identico_ao_golden() {
		JsonNode corpo = pedido();
		assertThat(Oraculo12b.JSON.writeValueAsString(corpo)).isEqualTo(Oraculo12b.JSON.writeValueAsString(caso().get("parametros")));
		assertThat(corpo.toString()).doesNotContain("regras_do_nicho");
	}

	@Test
	void cav12_4_nicho_sem_modelo_no_repositorio_segue_sem_as_regras_sem_derrubar_o_pedido() {
		JsonNode corpo = pedido("nicho", "nicho-que-saiu-do-repositorio", "nicho_versao", 1);
		assertThat(corpo.path("system")).hasSize(3);
		assertThat(Oraculo12b.JSON.writeValueAsString(corpo)).isEqualTo(Oraculo12b.JSON.writeValueAsString(caso().get("parametros")));
	}

	@Test
	void cav12_5_montarSystem_sem_regras_e_o_de_sempre_e_com_regras_so_acrescenta_um_bloco() {
		var config = configs.config(numA);
		List<Map<String, Object>> sem = IaNaNuvem.montarSystem(config);
		assertThat(IaNaNuvem.montarSystem(config, null)).isEqualTo(sem);
		List<Map<String, Object>> com = IaNaNuvem.montarSystem(config, "R");
		assertThat(com).hasSize(sem.size() + 1);
		assertThat(com.get(0)).isEqualTo(sem.get(0));
		assertThat(com.subList(2, 4)).isEqualTo(sem.subList(1, 3));
	}
}
