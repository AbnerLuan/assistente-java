package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * CA11a.13 (D14): resumo, catálogo e carteira. O texto que cada um devolve ao modelo é comparado, byte a byte, com o do Python 3.13
 * para ~75 corpos da Central (a tabela gerada pelo script: os de test_catalogo_malformado_*, test_carteira_malformada_*,
 * test_resumo_com_texto_de_tipo_errado_*, os três test_ca19_9_resumo_*, arredondamento HALF_EVEN do binário exato, -0,0%, 1e300,
 * inteiro além do double, tarefas com até 50 itens e as horas locais). Mais as consultas de {@code lembrarEm}: o
 * {@code datetime.fromisoformat} do Python 3.13 contra a tabela de 50 entradas (formato básico, frações, Z, semanas ISO).
 */
@Timeout(300)
class CentralResumoCarteiraTest extends BaseDaCentral {

	private static final Set<String> FERRAMENTAS = Set.of("central_resumo", "central_catalogo", "central_carteira");

	static Stream<Arguments> respostas() {
		return CasosDoPython.casos("respostas").filter(a -> FERRAMENTAS.contains(((JsonNode) a.get()[1]).get("ferramenta").asString()));
	}

	// port: test_resumo_com_texto_de_tipo_errado_devolve_string, test_catalogo_malformado_nao_quebra_o_loop, test_carteira_malformada_nao_quebra_o_loop,
	// test_carteira_avisa_cotacao_desatualizada, test_ca19_9_resumo_com_tarefas, test_ca19_9_resumo_com_tarefas_estranhas_nao_quebra, test_ca19_9_resumo_sem_tarefas_igual_ao_de_antes
	@ParameterizedTest(name = "{0}")
	@MethodSource("respostas")
	void ca11a_13_o_texto_devolvido_ao_modelo_bate_com_o_do_python(String rotulo, JsonNode caso) throws Exception {
		central.roteiro(Resp.jsonCru(200, caso.get("corpo_raw").asString().getBytes(StandardCharsets.UTF_8)));
		String nome = caso.get("ferramenta").asString();
		var a = CasosDoPython.argumentos(caso.get("args"));
		if (!caso.get("erro").isNull()) {
			assertThat(falha(nome, a).getMessage()).isEqualTo(caso.get("erro").asString());
			return;
		}
		assertThat(exec(nome, a)).isEqualTo(caso.get("saida").asString());
		assertThat(primeiroPedido().relativo()).isEqualTo(caso.get("caminho").asString());
	}

	// port: test_*_malformado_nao_quebra_o_loop (pelo laco: o content e sempre string e o laco termina)
	@Test
	void ca11a_13_catalogo_e_carteira_malformados_pelo_laco_voltam_string_e_o_laco_termina() {
		central.roteiro(Resp.json(200, "{\"categorias\":[1,\"x\",null,{\"nome\":null}],\"contas\":[{}],\"modalidades\":[null,{\"a\":1},\"Corrida\"]}"),
				Resp.json(200, "{\"patrimonio\":\"mil\",\"resultadoPct\":true,\"classes\":[null,1,{}],\"ativos\":[{},{\"codigo\":null}]}"),
				Resp.json(200, "{\"texto\":123}"));
		var res = rodarPelaConversa(DONO, mid("MALF"), chamada("central_catalogo", entrada()), chamada("central_carteira", entrada()),
				chamada("central_resumo", entrada()));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(res).hasSize(3);
		for (JsonNode r : res) {
			assertThat(ehErro(r)).isFalse();
			assertThat(r.get("content").isString()).isTrue();
		}
	}

	// --- o que a spec nomeia na carteira ---

	@Test
	void ca11a_13_carteira_com_reais_pct_interrogacao_e_o_aviso_de_cotacao() throws Exception {
		central.roteiro(Resp.json(200, "{\"patrimonio\":1234.5,\"custo\":\"x\",\"resultado\":-0.0,\"resultadoPct\":0.25,"
				+ "\"ativos\":[{\"codigo\":\"BTC\",\"classe\":\"Cripto\",\"valor\":10.0,\"cotacaoDesatualizada\":true}],"
				+ "\"atualizacao\":{\"falhas\":[\"PETR4\"],\"semTokenBrapi\":true}}"));
		String saida = exec("central_carteira");
		assertThat(saida).contains("R$ 1.234,50").contains("custo ?").contains("(25,0%)").contains("R$ -0,00")
				.contains("[cotação desatualizada]").contains("cotação desatualizada em BTC")
				.contains("falhou a atualização de PETR4").contains("a Central está sem token da Brapi para buscar cotações")
				.contains("Atenção, avise o usuário: ");
	}

	@Test
	void ca11a_13_percentual_negativo_que_arredonda_a_zero_mantem_o_sinal() throws Exception {
		central.roteiro(Resp.json(200, "{\"patrimonio\":1,\"resultadoPct\":-0.0004}"));
		assertThat(exec("central_carteira")).contains("(-0,0%)");
	}

	@Test
	void ca11a_13_inteiro_json_alem_do_double_lanca_o_overflow_do_python() {
		central.roteiro(Resp.jsonCru(200, ("{\"patrimonio\": 1" + "0".repeat(400) + "}").getBytes(StandardCharsets.UTF_8)));
		assertThat(falha("central_carteira", entrada()).getMessage()).isEqualTo("int too large to convert to float");
	}

	@Test
	void ca11a_13_real_enorme_1e300_nao_quebra_e_nao_finito_vira_interrogacao() throws Exception {
		central.roteiro(Resp.jsonCru(200, "{\"patrimonio\": 1e300, \"custo\": 1e400, \"resultado\": NaN}".getBytes(StandardCharsets.UTF_8)));
		String saida = exec("central_carteira");
		assertThat(saida).contains("custo ?").contains("resultado ?");
		assertThat(saida).startsWith("Patrimônio: R$ 1.000.000.000.000.000.052.");
	}

	// port: test_carteira_parametro_atualizar (false/"False" mandam a query, o resto nao)
	@ParameterizedTest
	@ValueSource(strings = {"false", "False", " FALSE ", "FaLsE"})
	void ca11a_13_atualizar_false_em_texto_manda_a_query(String valor) throws Exception {
		exec("central_carteira", entrada("atualizar", valor));
		assertThat(primeiroPedido().alvo()).isEqualTo(PREFIXO + "/carteira?atualizar=false");
	}

	@Test
	void ca11a_13_atualizar_booleano_false_manda_a_query_e_true_nulo_e_ausente_nao() throws Exception {
		exec("central_carteira", entrada("atualizar", false));
		exec("central_carteira", entrada("atualizar", true));
		exec("central_carteira", entrada("atualizar", null));
		exec("central_carteira", entrada());
		exec("central_carteira", entrada("atualizar", "true"));
		var alvos = central.pedidos().stream().map(p -> p.alvo()).toList();
		assertThat(alvos).containsExactly(PREFIXO + "/carteira?atualizar=false", PREFIXO + "/carteira", PREFIXO + "/carteira",
				PREFIXO + "/carteira", PREFIXO + "/carteira");
	}

	// port: test_404_da_carteira_ainda_nao_disponivel
	@Test
	void ca11a_13_404_da_carteira_diz_que_ainda_nao_esta_disponivel_e_nao_e_erro() {
		central.roteiro(Resp.texto(404, "Not Found"), Resp.vazio(404), Resp.json(404, Map.of("erro", "x", "mensagem", "y")));
		var res = rodarPelaConversa(DONO, mid("C404"), chamada("central_carteira", entrada()), chamada("central_carteira", entrada()),
				chamada("central_carteira", entrada()));
		for (JsonNode r : res) {
			assertThat(ehErro(r)).isFalse();
			assertThat(conteudo(r)).isEqualTo("A consulta da carteira ainda não está disponível na Central.");
		}
	}

	@Test
	void ca11a_13_outros_4xx_na_carteira_e_no_catalogo_sao_erro() {
		central.roteiro(Resp.json(422, Map.of("erro", "regra_negocio", "mensagem", "x", "codigo", "C1")), Resp.texto(404, "nf"));
		assertThat(falha("central_carteira", entrada()).getMessage()).isEqualTo("x (código: C1)");
		assertThat(falha("central_catalogo", entrada()).getMessage()).isEqualTo("A Central recusou o pedido (HTTP 404).");
	}

	// --- resumo ---

	@Test
	void ca11a_13_resumo_manda_escopo_e_data_e_devolve_o_texto_com_strip() throws Exception {
		central.roteiro(Resp.json(200, Map.of("texto", "  Resumo do dia  ")));
		assertThat(exec("central_resumo", entrada("escopo", "financas", "data", "2026-10-12"))).isEqualTo("Resumo do dia");
		assertThat(primeiroPedido().alvo()).isEqualTo(PREFIXO + "/resumo?escopo=financas&data=2026-10-12");
	}

	@Test
	void ca11a_13_resumo_sem_texto_volta_o_json_no_json_dumps_do_python_com_separadores_padrao() throws Exception {
		central.roteiro(Resp.json(200, "{\"a\":1,\"b\":[1,2.5,\"ç\"],\"c\":{\"d\":null,\"e\":true}}"));
		assertThat(exec("central_resumo")).isEqualTo("{\"a\": 1, \"b\": [1, 2.5, \"ç\"], \"c\": {\"d\": null, \"e\": true}}");
	}

	// port: test_ca19_9_resumo_com_tarefas
	@Test
	void ca11a_13_resumo_com_tarefas_acrescenta_as_linhas_com_id_e_lembrete_em_sao_paulo() throws Exception {
		central.roteiro(Resp.json(200, "{\"texto\":\"Saldo R$ 10,00. Tarefas: 2 atrasadas, 1 para hoje.\",\"pendencias\":[{\"descricao\":\"do painel\"}],"
				+ "\"tarefas\":{\"atrasadas\":2,\"hoje\":1,\"itens\":[{\"id\":5,\"texto\":\"Pagar IPVA (atrasada, alta)\",\"lembrarEm\":\"2036-05-25T11:00:00Z\"},"
				+ "{\"id\":9,\"texto\":\"Ligar pro dentista (hoje)\"}]}}"));
		String saida = exec("central_resumo");
		assertThat(saida).startsWith("Saldo R$ 10,00. Tarefas: 2 atrasadas, 1 para hoje.");
		assertThat(saida).contains(
				"\n\nTarefas atrasadas e de hoje (o id serve para central_pendencia_concluir, central_pendencia_reabrir e central_pendencia_editar):\n");
		assertThat(saida).contains("- id 5: Pagar IPVA (atrasada, alta); lembrete: 25/05/2036 08:00").contains("- id 9: Ligar pro dentista (hoje)");
	}

	// port: test_ca19_9_resumo_sem_tarefas_igual_ao_de_antes
	@Test
	void ca11a_13_resumo_sem_tarefas_fica_igual_ao_de_antes() throws Exception {
		central.roteiro(Resp.json(200, Map.of("texto", "Resumo.")));
		assertThat(exec("central_resumo")).isEqualTo("Resumo.");
	}

	@Test
	void ca11a_13_tarefas_acima_de_50_cortam_com_e_mais_n() throws Exception {
		var itens = new StringBuilder();
		for (int i = 1; i <= 57; i++) {
			itens.append(i > 1 ? "," : "").append("{\"id\":").append(i).append(",\"texto\":\"T").append(i).append("\"}");
		}
		central.roteiro(Resp.json(200, "{\"texto\":\"R\",\"tarefas\":{\"itens\":[" + itens + "]}}"));
		String saida = exec("central_resumo");
		assertThat(saida).contains("- id 50: T50").doesNotContain("- id 51").endsWith("\n… e mais 7");
	}

	// --- FromIsoFormat (datetime.fromisoformat do 3.13), pelo lembrarEm do resumo ---

	static Stream<Arguments> horas() {
		var l = new java.util.ArrayList<Arguments>();
		int i = 0;
		try (var in = CentralResumoCarteiraTest.class.getResourceAsStream("/central/horas-python.json")) {
			for (JsonNode c : ServidorLoopback.JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8))) {
				l.add(Arguments.of(String.format("%02d [%s]", i++, c.get("entrada").asString().replaceAll("\\p{Cntrl}", "?")), c));
			}
		}
		catch (java.io.IOException erro) {
			throw new IllegalStateException(erro);
		}
		return l.stream();
	}

	// port: CA11a.13 (hora local), FromIsoFormat contra tabela do Python 3.13: validos, invalidos e semanas ISO
	@ParameterizedTest(name = "{0}")
	@MethodSource("horas")
	void ca11a_13_hora_local_do_lembrar_em_bate_com_o_fromisoformat_do_python(String rotulo, JsonNode caso) throws Exception {
		var corpo = new java.util.LinkedHashMap<String, Object>();
		var item = new java.util.LinkedHashMap<String, Object>();
		item.put("id", 1);
		item.put("texto", "t");
		item.put("lembrarEm", caso.get("entrada").asString());
		corpo.put("texto", "R");
		corpo.put("tarefas", Map.of("itens", java.util.List.of(item)));
		central.roteiro(Resp.json(200, corpo));
		if (!caso.get("erro").isNull()) {
			assertThat(falha("central_resumo", entrada()).getMessage()).isEqualTo(caso.get("erro").asString());
			return;
		}
		String saida = exec("central_resumo");
		String linha = saida.substring(saida.lastIndexOf("\n") + 1);
		String esperado = caso.get("saida").isNull() ? "- id 1: t" : "- id 1: t; lembrete: " + caso.get("saida").asString();
		assertThat(linha).isEqualTo(esperado);
	}
}
