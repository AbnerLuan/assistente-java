package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/**
 * CA11a.2 (D3, D10, D11, D12): perfil e oferta. No PESSOAL, o bean da Central é o {@code FerramentasDaCentral}; o agente sem
 * {@code central} habilitada não recebe nenhuma central_*; com {@code central}, as 16 saem na ordem do recurso (o JSON que o
 * Python exportou, byte a byte) e só na conversa do dono. Os schemas são os do Python e o executor aceita toda propriedade
 * deles. (O ATENDIMENTO está em CentralNoAtendimentoTest; sem URL ou token, em CentralSemUrlTest e CentralSemTokenTest.)
 */
@Timeout(180)
class CentralOfertaTest extends BaseDaCentral {

	private static List<JsonNode> doPython() throws Exception {
		try (var in = CentralOfertaTest.class.getResourceAsStream("/central/ferramentas-python-11a.json")) {
			var l = new ArrayList<JsonNode>();
			ServidorLoopback.JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8)).forEach(l::add);
			return l;
		}
	}

	@Test
	void ca11a_2_no_pessoal_o_bean_e_o_FerramentasDaCentral_e_a_config_existe() {
		assertThat(centralDoCerebro).isNotNull();
		assertThat(centralDoCerebro.getClass().getName()).isEqualTo("br.com.confirmia.assistente.central.FerramentasDaCentral");
		assertThat(config).isNotNull();
	}

	// port: test_sem_central_habilitada_nenhuma_ferramenta_central, test_ca16_1_sem_central_habilitada_nao_sao_oferecidas
	@Test
	void ca11a_2_agente_sem_central_habilitada_nao_recebe_nenhuma_central() {
		long agente = agenteCom(SONNET, "[\"lembretes\",\"historico\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		falar(DONO, "oi");
		var oferecidas = oferecidas();
		assertThat(soCentral(oferecidas)).isEmpty();
		assertThat(oferecidas).contains("criar_lembrete", "buscar_historico");
	}

	// port: test_com_central_habilitada_as_21_ferramentas_e_executores (21 -> 16 na 11a), test_ca16_1_sete_em_ferramentas_e_executores,
	// test_ca16_1_oferecidas_ao_agente_com_central_na_conversa_do_dono
	@Test
	void ca11a_2_com_central_habilitada_as_16_saem_na_ordem_do_recurso_na_conversa_do_dono() throws Exception {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		falar(DONO, "oi");
		assertThat(soCentral(oferecidas())).containsExactlyElementsOf(NOMES);
		assertThat(centralDoCerebro.executores().keySet()).containsAll(NOMES);
		// o JSON de cada uma que vai ao modelo e o do Python, na mesma ordem das chaves
		var tools = claude.doAgente().getFirst().json().get("tools");
		var enviadas = new ArrayList<JsonNode>();
		tools.forEach(t -> {
			if (NOMES.contains(t.path("name").asString())) {
				enviadas.add(t);
			}
		});
		var esperadas = doPython();
		assertThat(enviadas).hasSize(16);
		for (int i = 0; i < 16; i++) {
			assertThat(enviadas.get(i).toString()).as(NOMES.get(i)).isEqualTo(esperadas.get(i).toString());
		}
	}

	@Test
	void ca11a_2_o_recurso_do_bean_e_o_do_python_byte_a_byte_na_ordem() throws Exception {
		var doBean = centralDoCerebro.ferramentas();
		var esperadas = doPython();
		assertThat(doBean).hasSizeGreaterThanOrEqualTo(16);
		assertThat(doBean.subList(0, 16).stream().map(JsonNode::toString).toList())
			.containsExactlyElementsOf(esperadas.stream().map(JsonNode::toString).toList());
		assertThat(doBean.subList(0, 16).stream().map(f -> f.get("name").asString()).toList()).containsExactlyElementsOf(NOMES);
	}

	// port: test_schemas_sao_validos_e_executores_aceitam_todas_as_propriedades
	@Test
	void ca11a_2_schemas_validos_e_o_executor_aceita_toda_propriedade() throws Exception {
		assertThat(centralDoCerebro.ferramentas()).hasSizeGreaterThanOrEqualTo(16);
		for (JsonNode f : centralDoCerebro.ferramentas().subList(0, 16)) {
			String nome = f.get("name").asString();
			JsonNode schema = f.get("input_schema");
			assertThat(schema.get("type").asString()).isEqualTo("object");
			Set<String> props = new java.util.LinkedHashSet<>();
			schema.path("properties").propertyNames().forEach(props::add);
			for (JsonNode r : schema.path("required")) {
				assertThat(props).as("required de " + nome).contains(r.asString());
			}
			assertThat(ServidorLoopback.JSON.writeValueAsString(f)).isNotBlank();
			for (String p : props) {
				// cada propriedade sozinha: nunca "unexpected keyword argument" (o Claude mandaria um campo legitimo)
				try {
					exec(nome, convDoDono(), ServidorLoopback.JSON.createObjectNode().put(p, "x"));
				}
				catch (Exception erro) {
					assertThat(String.valueOf(erro.getMessage())).as(nome + "." + p).doesNotContain("unexpected keyword argument");
				}
			}
		}
	}

	// port: test_decimal_v2_schema_aceita_number_ou_string
	@Test
	void ca11a_2_campos_decimais_do_schema_aceitam_number_ou_string() throws Exception {
		var porNome = new java.util.HashMap<String, JsonNode>();
		doPython().forEach(f -> porNome.put(f.get("name").asString(), f.get("input_schema").get("properties")));
		var doBean = new java.util.HashMap<String, JsonNode>();
		centralDoCerebro.ferramentas().forEach(f -> doBean.put(f.get("name").asString(), f.get("input_schema").get("properties")));
		assertThat(doBean.keySet()).containsAll(NOMES);
		for (String[] par : new String[][] { { "central_lancar", "valor" }, { "central_peso", "pesoKg" },
				{ "central_peso", "cinturaCm" }, { "central_treino", "distanciaKm" } }) {
			JsonNode tipo = doBean.get(par[0]).get(par[1]).get("type");
			var tipos = new java.util.TreeSet<String>();
			tipo.forEach(t -> tipos.add(t.asString()));
			assertThat(tipos).as(par[0] + "." + par[1]).containsExactly("number", "string");
		}
		assertThat(doBean.keySet()).containsAll(NOMES);
	}

	// port: test_ca16_1_input_schema_so_com_os_parametros_da_tabela, test_ca16_1_tipos_e_limites_do_schema, test_ca16_1_descricoes_regras
	@Test
	void ca11a_2_consultas_da_rn97_tem_so_os_parametros_da_tabela_limites_e_descricoes() {
		Map<String, Set<String>> esperado = Map.of("central_fluxo_mes", Set.of("competencia"), "central_lancamentos",
				Set.of("busca", "competencia", "ano", "tipo", "categoria", "limite"), "central_metas", Set.of("ano"),
				"central_saude", Set.of("data"), "central_estudos", Set.of("ano"), "central_proventos", Set.of("ano", "mes"),
				"central_compras", Set.of());
		var porNome = new java.util.HashMap<String, JsonNode>();
		centralDoCerebro.ferramentas().forEach(f -> porNome.put(f.get("name").asString(), f));
		esperado.forEach((nome, props) -> {
			JsonNode f = porNome.get(nome);
			assertThat(f).as(nome).isNotNull();
			var atuais = new java.util.HashSet<String>();
			f.get("input_schema").path("properties").propertyNames().forEach(atuais::add);
			assertThat(atuais).as(nome).isEqualTo(props);
			assertThat(f.get("input_schema").path("required")).as("tudo opcional em " + nome).isEmpty();
			assertThat(f.get("description").asString()).contains("sem inventar");
		});
		JsonNode lanc = porNome.get("central_lancamentos").get("input_schema").get("properties");
		assertThat(lanc.get("limite").get("minimum").asInt()).isEqualTo(1);
		assertThat(lanc.get("limite").get("maximum").asInt()).isEqualTo(50);
		assertThat(lanc.get("ano").get("minimum").asInt()).isEqualTo(2000);
		assertThat(lanc.get("ano").get("maximum").asInt()).isEqualTo(2100);
		assertThat(porNome.get("central_proventos").get("input_schema").get("properties").get("mes").get("maximum").asInt())
			.isEqualTo(12);
		assertThat(porNome.get("central_lancamentos").get("description").asString()).contains("nunca escolha sozinho");
		assertThat(porNome.get("central_resumo").get("description").asString()).contains("central_fluxo_mes");
	}

	static List<String> nomes() {
		return NOMES;
	}

	// port: test_campo_extra_nas_outras_vira_is_error_sem_rede
	@ParameterizedTest
	@MethodSource("nomes")
	void ca11a_2_argumento_a_mais_da_o_erro_do_python_sem_rede(String nome) {
		Exception e = falha(nome, convDoDono(), com(args(nome), "hack", "1"));
		if (ESCRITAS.contains(nome)) {
			assertThat(e.getMessage()).isEqualTo("Campos que a Central não aceita aqui: hack.");
		}
		else {
			assertThat(e.getMessage()).isEqualTo(nome + "() got an unexpected keyword argument 'hack'");
		}
		semPedidos();
	}
}
