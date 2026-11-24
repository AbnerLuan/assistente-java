package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.3 (oferta e ordem, D13 e D16) e CA11c.16 (descricoes do recurso): o grupo {@code central} passa de 21 para 37, na ordem do
 * {@code FERRAMENTAS_CENTRAL} do Python 2615734; o {@code tools} que a Anthropic falsa recebe e o recurso, byte a byte; o recurso
 * {@code src/main/resources/central/ferramentas.json} e o do Python (o que o {@code exportar_ferramentas_central.py conferir} compara); cada
 * propriedade de cada {@code input_schema} e aceita pela assinatura do executor. O ATENDIMENTO (CentralNoAtendimentoTest, que itera as 37) nao
 * recebe nenhuma.
 */
@Timeout(300)
class CentralOferta11cTest extends BaseDaCentral11c {

	private static List<JsonNode> doPython() throws Exception {
		try (var in = CentralOferta11cTest.class.getResourceAsStream("/central/ferramentas-python-11c.json")) {
			var l = new ArrayList<JsonNode>();
			ServidorLoopback.JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8)).forEach(l::add);
			return l;
		}
	}

	// port: test_qa_central.py::test_com_central_habilitada_as_37_ferramentas_e_executores
	@Test
	void ca11c_3_as_37_na_ordem_do_d16_com_executor_no_bean() {
		var nomes = centralDoCerebro.ferramentas().stream().map(f -> f.get("name").asString()).toList();
		assertThat(nomes).hasSize(37).containsExactlyElementsOf(NOMES).doesNotHaveDuplicates();
		assertThat(centralDoCerebro.executores().keySet().stream().filter(n -> n.startsWith("central_")).toList()).containsExactlyInAnyOrderElementsOf(NOMES);
	}

	@Test
	void ca11c_3_o_recurso_do_bean_e_o_do_python_novo_byte_a_byte_na_ordem() throws Exception {
		var esperadas = doPython();
		assertThat(esperadas).hasSize(37);
		var doBean = centralDoCerebro.ferramentas();
		assertThat(doBean).hasSize(37);
		for (int i = 0; i < 37; i++) {
			assertThat(doBean.get(i).toString()).as(NOMES.get(i)).isEqualTo(esperadas.get(i).toString());
		}
	}

	// o que o exportar_ferramentas_central.py conferir compara: src/main/resources/central/ferramentas.json (D16) x o Python
	@Test
	void ca11c_3_o_arquivo_do_recurso_ferramentas_json_e_igual_ao_do_python_novo() throws Exception {
		JsonNode doRecurso = ServidorLoopback.JSON.readTree(Files.readString(Path.of("src/main/resources/central/ferramentas.json"), StandardCharsets.UTF_8));
		var esperadas = doPython();
		assertThat(doRecurso.size()).isEqualTo(37);
		for (int i = 0; i < 37; i++) {
			assertThat(doRecurso.get(i).toString()).as(NOMES.get(i)).isEqualTo(esperadas.get(i).toString());
		}
	}

	@Test
	void ca11c_3_o_dono_no_principal_recebe_as_37_na_ordem_e_o_tools_da_anthropic_e_o_recurso() throws Exception {
		oferecidasDoDono();
		assertThat(soCentral(oferecidas())).containsExactlyElementsOf(NOMES);
		var tools = claude.doAgente().getFirst().json().get("tools");
		var enviadas = new ArrayList<JsonNode>();
		tools.forEach(t -> {
			if (NOMES.contains(t.path("name").asString())) {
				enviadas.add(t);
			}
		});
		var esperadas = doPython();
		assertThat(enviadas).hasSize(37);
		for (int i = 0; i < 37; i++) {
			assertThat(enviadas.get(i).toString()).as(NOMES.get(i)).isEqualTo(esperadas.get(i).toString());
		}
	}

	// port: test_qa_central.py::test_schemas_sao_validos_e_executores_aceitam_todas_as_propriedades
	@Test
	void ca11c_3_cada_propriedade_de_cada_schema_e_aceita_pela_assinatura_do_executor() throws Exception {
		for (JsonNode f : centralDoCerebro.ferramentas()) {
			String nome = f.get("name").asString();
			JsonNode schema = f.get("input_schema");
			assertThat(schema.get("type").asString()).isEqualTo("object");
			Set<String> props = new LinkedHashSet<>();
			schema.path("properties").propertyNames().forEach(props::add);
			for (JsonNode r : schema.path("required")) {
				assertThat(props).as("required de " + nome).contains(r.asString());
			}
			for (String p : props) {
				try {
					exec(nome, convDoDono(), ServidorLoopback.JSON.createObjectNode().put(p, "x"));
				}
				catch (Exception erro) {
					assertThat(String.valueOf(erro.getMessage())).as(nome + "." + p).doesNotContain("unexpected keyword argument");
				}
			}
		}
	}

	static Stream<String> as16() {
		return NOMES_11C.stream();
	}

	// D12: as consultas so com nomeados (unexpected keyword argument) e as escritas com **campos (Campos que a Central nao aceita aqui)
	@ParameterizedTest
	@MethodSource("as16")
	void ca11c_3_argumento_a_mais_da_o_erro_do_python_sem_rede(String nome) {
		var e = falha(nome, convDoDono(), com(args(nome), "hack", "1"));
		boolean soNomeados = List.of("central_contas", "central_movimentacoes", "central_simular_aporte", "central_independencia", "central_lancamento_excluir",
				"central_movimentacao_excluir").contains(nome);
		if (soNomeados) {
			assertThat(e.getMessage()).isEqualTo(nome + "() got an unexpected keyword argument 'hack'");
		}
		else {
			assertThat(e.getMessage()).isEqualTo("Campos que a Central não aceita aqui: hack.");
		}
		semPedidos();
	}

	// port: test_qa_central.py::test_sem_central_habilitada_nenhuma_ferramenta_central
	@Test
	void ca11c_3_sem_o_grupo_central_nenhuma_das_37_e_oferecida() {
		assertThat(oferecidasSemCentral()).doesNotContainAnyElementsOf(NOMES);
	}

	// CA11c.16: as descricoes que mudaram saem do recurso (D11)
	@Test
	void ca11c_16_as_descricoes_alteradas_citam_o_que_o_python_cita() {
		String desfazer = ferramenta("central_desfazer").get("description").asString();
		for (String trecho : List.of("conta fixa", "edição de uma pendência", "criação de uma conta fixa", "edição de um lançamento",
				"exclusão de um lançamento",
				"id novo", "compra marcada", "movimentação de investimento", "saldo manual", "snapshot")) {
			assertThat(desfazer).as(trecho).contains(trecho);
		}
		assertThat(ferramenta("central_catalogo").get("description").asString()).contains("ativos");
		String lancamentos = ferramenta("central_lancamentos").get("description").asString();
		assertThat(lancamentos).contains("id").contains("gerado: true");
		assertThat(ferramenta("central_compras").get("description").asString()).contains("id");
	}
}
