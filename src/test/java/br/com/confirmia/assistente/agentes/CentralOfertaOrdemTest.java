package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import tools.jackson.databind.JsonNode;

/**
 * CA26.2: os nomes dos executores registrados são os da oferta ao modelo, os mesmos 37, na mesma ordem; nenhuma ferramenta
 * oferecida fica sem executor e nenhum executor fica sem oferta.
 */
@Timeout(180)
class CentralOfertaOrdemTest extends BaseDaCentral {

	private static List<String> nomesDoFixture() throws Exception {
		try (var in = CentralOfertaOrdemTest.class.getResourceAsStream("/central/ferramentas-python-11c.json")) {
			var nomes = new ArrayList<String>();
			ServidorLoopback.JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8))
					.forEach((JsonNode f) -> nomes.add(f.get("name").asString()));
			return nomes;
		}
	}

	@Test
	void ca26_2_nomes_dos_executores_sao_os_da_oferta_na_mesma_ordem() {
		var oferta = centralDoCerebro.ferramentas().stream().map(f -> f.get("name").asString()).toList();
		var executores = new ArrayList<>(centralDoCerebro.executores().keySet());
		assertThat(oferta).hasSize(37);
		assertThat(executores).containsExactlyElementsOf(oferta);
	}

	@Test
	void ca26_2_nomes_dos_executores_sao_os_do_fixture_do_python_na_ordem() throws Exception {
		var executores = new ArrayList<>(centralDoCerebro.executores().keySet());
		assertThat(executores).containsExactlyElementsOf(nomesDoFixture()).containsExactlyElementsOf(NOMES);
	}

	@Test
	void ca26_2_toda_ferramenta_da_oferta_tem_executor_e_nenhum_nome_se_repete() {
		var oferta = centralDoCerebro.ferramentas().stream().map(f -> f.get("name").asString()).toList();
		assertThat(oferta).doesNotHaveDuplicates();
		for (String nome : oferta) {
			assertThat(centralDoCerebro.executores().get(nome)).as("executor de " + nome).isNotNull();
		}
		assertThat(centralDoCerebro.executores()).hasSameSizeAs(oferta);
	}
}
