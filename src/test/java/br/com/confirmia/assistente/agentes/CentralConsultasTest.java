package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import br.com.confirmia.assistente.base.teste.Propaga;
import tools.jackson.databind.JsonNode;

/**
 * CA11a.14 (D15): as sete consultas da RN-97 (fluxo_mes, lancamentos, metas, saude, estudos, proventos, compras). Os 180 casos de
 * parâmetro (os válidos, os 90 inválidos de test_ca16_3_*, o argumento a mais, o resumo e a carteira) vêm da tabela do Python: a
 * query crua (urlencode) na ordem da função, ou a mensagem exata do erro, sem nenhum pedido. As respostas ({@code texto} e
 * {@code Dados:} compacto, corte de 6.000 pontos de código) também.
 */
@Timeout(300)
class CentralConsultasTest extends BaseDaCentral {

	static final String TEXTO_404 = "Essa consulta ainda não está disponível na Central.";
	static final String VAZIO = "A Central não devolveu dados para essa consulta.";

	static Stream<Arguments> parametros() {
		return CasosDoPython.casos("consultas").filter(a -> !((JsonNode) a.get()[1]).get("ferramenta").asString().equals("central_desfazer"));
	}

	// port: test_ca16_2_*, test_parametros_em_texto_aceitos_e_normalizados, test_parametros_validos_nas_outras, test_ca16_3_parametro_invalido_sem_rede,
	// test_ca16_3_erro_diz_a_regra, test_ca16_3_separadores_que_str_splitlines_trata_como_quebra, test_ca16_3_parametro_desconhecido_direto_nao_sai,
	// test_escopo_invalido_recusado_sem_rede, test_carteira_parametro_atualizar
	@ParameterizedTest(name = "{0}")
	@MethodSource("parametros")
	void ca11a_14_query_ou_erro_de_cada_chamada_bate_com_o_python(String rotulo, JsonNode caso) throws Exception {
		String nome = caso.get("ferramenta").asString();
		var a = CasosDoPython.argumentos(caso.get("args"));
		if (!caso.get("erro").isNull()) {
			Exception e = falha(nome, a);
			assertThat(e.getMessage()).isEqualTo(caso.get("erro").asString());
			semPedidos();
			return;
		}
		exec(nome, a);
		assertThat(central.pedidos()).hasSize(1);
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo(caso.get("metodo").asString());
		String query = caso.get("query").asString();
		assertThat(p.alvo()).isEqualTo(PREFIXO + caso.get("caminho").asString() + (query.isEmpty() ? "" : "?" + query));
		assertThat(p.header("authorization")).isEqualTo("Bearer " + TOKEN);
		assertThat(p.temHeader("idempotency-key")).isFalse();
		assertThat(p.corpo()).isEmpty();
	}

	// --- GET certo, token, texto + Dados ---

	private static String rel(String nome) {
		return switch (nome) {
			case "central_fluxo_mes" -> "/fluxo/mes";
			case "central_lancamentos" -> "/lancamentos";
			case "central_metas" -> "/metas";
			case "central_saude" -> "/saude";
			case "central_estudos" -> "/estudos";
			case "central_proventos" -> "/proventos";
			default -> "/compras";
		};
	}

	private static String queryEsperada(String nome) {
		return switch (nome) {
			case "central_fluxo_mes" -> "{\"competencia\":\"2026-10\"}";
			case "central_lancamentos" -> "{\"busca\":\"mercado\",\"ano\":\"2026\",\"tipo\":\"DESPESA\",\"limite\":\"5\"}";
			case "central_metas", "central_estudos" -> "{\"ano\":\"2026\"}";
			case "central_saude" -> "{\"data\":\"2026-10-18\"}";
			case "central_proventos" -> "{\"ano\":\"2026\",\"mes\":\"3\"}";
			default -> "{}";
		};
	}

	static List<String> novas() {
		return NOVAS;
	}

	// port: test_ca16_2_chamada_certa_e_texto_com_dados
	@ParameterizedTest
	@MethodSource("novas")
	void ca11a_14_chamada_certa_e_o_texto_com_dados_compactos(String nome) throws Exception {
		String saida = exec(nome, args(nome));
		assertThat(central.pedidos()).hasSize(1);
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo(PREFIXO + rel(nome));
		assertThat(p.header("Authorization")).isEqualTo("Bearer " + TOKEN);
		assertThat(p.temHeader("Idempotency-Key")).isFalse();
		String texto = "Texto de " + PREFIXO + rel(nome);
		assertThat(saida).isEqualTo(texto + "\n\nDados: {\"caminho\":\"" + PREFIXO + rel(nome) + "\",\"query\":" + queryEsperada(nome)
				+ ",\"total\":1234.5}");
	}

	// port: test_ca16_2_sem_parametros_nenhum_vai_na_query
	@ParameterizedTest
	@MethodSource("novas")
	void ca11a_14_sem_parametros_nenhum_vai_na_query(String nome) throws Exception {
		exec(nome);
		assertThat(primeiroPedido().alvo()).isEqualTo(PREFIXO + rel(nome));
	}

	// port: test_ca16_2_pelo_loop_do_agente
	@ParameterizedTest
	@MethodSource("novas")
	void ca11a_14_pelo_laco_cada_consulta_volta_com_dados_e_sem_token(String nome) {
		var res = rodarPelaConversa(DONO, mid("Q7"), chamada(nome, args(nome)));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(res.getFirst())).isFalse();
		assertThat(conteudo(res.getFirst())).contains("Dados: ").doesNotContain(TOKEN);
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_parametros_em_texto_pelo_loop
	@Test
	void ca11a_14_ano_e_limite_em_texto_e_tipo_em_minusculas_pelo_laco_sao_aceitos() {
		var res = rodarPelaConversa(DONO, mid("TXT"), chamada("central_lancamentos", entrada("ano", "2026", "limite", "10", "tipo", "despesa")));
		assertThat(ehErro(res.getFirst())).isFalse();
		assertThat(primeiroPedido().query()).isEqualTo("ano=2026&tipo=DESPESA&limite=10");
	}

	// port: CA11a.14 "ano 2026 e tipo despesa sao aceitos e os limites valem inclusive" (e a ordem da query e a da funcao, nao a do modelo)
	@Test
	void ca11a_14_a_query_sai_na_ordem_dos_argumentos_da_funcao_e_nao_na_do_modelo() throws Exception {
		exec("central_lancamentos", entrada("limite", 50, "tipo", "despesa", "categoria", "Transporte", "ano", "2026", "busca", "uber",
				"competencia", "2026-09"));
		assertThat(primeiroPedido().query()).isEqualTo("busca=uber&competencia=2026-09&ano=2026&tipo=DESPESA&categoria=Transporte&limite=50");
		central.zerar();
		exec("central_proventos", entrada("mes", 12, "ano", "2025"));
		assertThat(primeiroPedido().query()).isEqualTo("ano=2025&mes=12");
	}

	// port: test_ca16_2_busca_nao_vai_para_o_log
	@Test
	void ca11a_14_a_busca_e_a_categoria_nao_vao_para_o_log() throws Exception {
		exec("central_lancamentos", entrada("busca", "farmacia-xyz-pessoal", "categoria", "Saúde-secreta"));
		assertThat(log.tudo()).doesNotContain("farmacia-xyz-pessoal").doesNotContain("Saúde-secreta");
		assertThat(log.tem("INFO", "Central GET /lancamentos: 200")).isTrue();
		assertThat(logCompleto.tudo()).doesNotContain(TOKEN);
	}

	// port: test_ca16_2_leitura_nao_consome_chave_de_escrita
	@Test
	void ca11a_14_leitura_nao_consome_chave_de_escrita() {
		String m = mid("S16");
		var passos = new ArrayList<Passo>();
		for (String nome : NOVAS) {
			passos.add(() -> exec(nome, args(nome)));
		}
		passos.add(lancar());
		emTurno(m, passos.toArray(new Passo[0]));
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1");
	}

	// --- 404 e erros ---

	static Stream<Arguments> respostas404() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS) {
			l.add(Arguments.of(nome, "texto"));
			l.add(Arguments.of(nome, "vazio"));
			l.add(Arguments.of(nome, "json"));
		}
		return l.stream();
	}

	// port: test_ca16_5_404_vira_texto_normal, test_ca16_5_404_pelo_loop_nao_e_erro
	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("respostas404")
	void ca11a_14_404_vira_o_texto_de_nao_disponivel_e_nao_e_erro(String nome, String tipo) throws Exception {
		central.roteiro(switch (tipo) {
			case "texto" -> Resp.texto(404, "Not Found");
			case "vazio" -> Resp.vazio(404);
			default -> Resp.json(404, Map.of("erro", "nao_encontrado", "mensagem", "x " + TOKEN));
		});
		assertThat(exec(nome, args(nome))).isEqualTo(TEXTO_404);
		central.roteiro(Resp.texto(404, "Not Found"));
		var res = rodarPelaConversa(DONO, mid("Q404"), chamada(nome, args(nome)));
		assertThat(ehErro(res.getFirst())).isFalse();
		assertThat(conteudo(res.getFirst())).isEqualTo(TEXTO_404);
	}

	// port: test_ca16_5_422_categoria_desconhecida_devolve_sugestoes
	@Test
	void ca11a_14_422_com_sugestoes_chega_ao_modelo_e_a_query_leva_a_categoria_pedida() {
		central.roteiro(Resp.json(422, Map.of("erro", "categoria_desconhecida", "mensagem", "Categoria 'Saude' não existe.", "sugestoes",
				java.util.Arrays.asList("Saúde", "Saúde mental 🧠", null, 3))));
		var res = rodarPelaConversa(DONO, mid("Q422"), chamada("central_lancamentos", entrada("categoria", "Saude")));
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).isEqualTo("Erro: Categoria 'Saude' não existe. Sugestões da Central: Saúde, Saúde mental 🧠. "
				+ "Pergunte ao usuário qual usar; não escolha sozinho.");
		assertThat(primeiroPedido().query()).isEqualTo("categoria=Saude");
	}

	// port: test_ca16_5_400_do_mes_se_vier_e_erro_comum
	@Test
	void ca11a_14_400_e_erro_comum_e_o_texto_vem_da_central() {
		central.roteiro(Resp.json(400, Map.of("erro", "dados_invalidos", "mensagem", "mes inválido")));
		assertThat(falha("central_proventos", entrada("mes", 3)).getMessage()).isEqualTo("mes inválido");
	}

	// --- _texto_e_dados (D15) ---

	static Stream<Arguments> dadosDoPython() {
		return CasosDoPython.casos("respostas").filter(a -> ((JsonNode) a.get()[1]).get("ferramenta").asString().equals("central_compras"));
	}

	// port: test_texto_e_dados_formato, test_resposta_sem_texto_so_dados, test_texto_de_tipo_errado_ou_vazio_vira_so_dados, test_corpo_vazio, test_corpo_so_com_texto_*,
	// test_ca16_6_lista_enorme_e_cortada_com_marca, test_ca16_6_texto_nunca_e_cortado, test_ca16_6_corte_na_fronteira, test_ca16_6_corte_conta_caracteres_unicode, test_unicode_e_emoji_nos_nomes_chegam_legiveis
	@ParameterizedTest(name = "{0}")
	@MethodSource("dadosDoPython")
	void ca11a_14_texto_e_dados_batem_com_o_python_inclusive_o_corte_de_6000_pontos_de_codigo(String rotulo, JsonNode caso) throws Exception {
		central.roteiro(Resp.jsonCru(200, caso.get("corpo_raw").asString().getBytes(StandardCharsets.UTF_8)));
		if (!caso.get("erro").isNull()) {
			assertThat(falha("central_compras", entrada()).getMessage()).isEqualTo(caso.get("erro").asString());
			return;
		}
		String saida = exec("central_compras");
		assertThat(saida).isEqualTo(caso.get("saida").asString());
		assertThat(saida.codePoints().noneMatch(c -> c >= 0xD800 && c <= 0xDFFF)).as("nenhum surrogate solto: o corte nao parte um emoji").isTrue();
	}

	@Test
	void ca11a_14_dados_acima_de_6000_pontos_de_codigo_saem_cortados_sem_partir_o_emoji() throws Exception {
		central.roteiro(Resp.json(200, Map.of("texto", "T", "x", "😀".repeat(12_000))));
		String saida = exec("central_saude");
		assertThat(saida).contains("Dados: ");
		String dados = saida.substring(saida.indexOf("Dados: ") + "Dados: ".length());
		assertThat(dados.codePointCount(0, dados.length())).isEqualTo(6000 + "… (cortado)".length());
		assertThat(dados).endsWith("… (cortado)");
		assertThat(new String(saida.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8)).isEqualTo(saida);
	}

	// port: test_ca16_6_corte_na_fronteira (6000 inteiro, 6001 corta)
	@ParameterizedTest
	@ValueSource(ints = {5999, 6000, 6001})
	void ca11a_14_corte_na_fronteira_de_6000(int tamanho) throws Exception {
		// {"x":"aaa"} tem 8 caracteres alem do valor
		central.roteiro(Resp.json(200, Map.of("texto", "T", "x", "a".repeat(tamanho - 8))));
		String saida = exec("central_saude");
		assertThat(saida).startsWith("T\n\nDados: {\"x\":\"a");
		assertThat(saida.endsWith("… (cortado)")).isEqualTo(tamanho > 6000);
	}

	// port: test_sete_consultas_simultaneas_nao_misturam
	@Test
	void ca11a_14_sete_consultas_simultaneas_com_threads_reais_nao_misturam_respostas() throws Exception {
		central.regra(p -> p.caminho().endsWith("/compras") ? Resp.json(200, Map.of("texto", "x", "caminho", p.caminho(), "query", p.params())).aposDormir(60)
				: null);
		convDoDono();
		ExecutorService pool = Executors.newFixedThreadPool(7);
		var largada = new CountDownLatch(1);
		try {
			var futuros = new LinkedHashMap<String, Future<String>>();
			for (String nome : NOVAS) {
				Callable<String> tarefa = () -> {
					largada.await();
					return exec(nome, args(nome));
				};
				futuros.put(nome, pool.submit(Propaga.call(tarefa)));
			}
			largada.countDown();
			for (var e : futuros.entrySet()) {
				String saida = e.getValue().get(30, TimeUnit.SECONDS);
				assertThat(saida).as(e.getKey()).contains("\"caminho\":\"" + PREFIXO + rel(e.getKey()) + "\"")
						.contains("\"query\":" + queryEsperada(e.getKey()));
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(central.pedidos()).hasSize(7);
	}

	@Test
	void ca11a_14_tres_consultas_diferentes_em_sequencia_no_mesmo_turno_do_laco() {
		var res = rodarPelaConversa(DONO, mid("Q3"), chamada("central_fluxo_mes", args("central_fluxo_mes")), chamada("central_metas", args("central_metas")),
				chamada("central_compras", entrada()));
		assertThat(res.stream().map(r -> ehErro(r)).toList()).containsExactly(false, false, false);
		assertThat(central.pedidos().stream().map(p -> p.relativo()).toList()).containsExactly("/fluxo/mes", "/metas", "/compras");
	}

	// port: test_spec16_consultas_central.py::test_ca16_6_lista_enorme_e_cortada_com_marca (spec 11c, D10: o corte e por item inteiro, com a nota, e nao mais "… (cortado)")
	@Test
	void ca11c_15_ca16_6_lista_enorme_e_cortada_por_item_inteiro_com_a_nota_e_nao_mais_com_cortado() throws Exception {
		var itens = new java.util.ArrayList<Map<String, Object>>();
		for (int i = 0; i < 5000; i++) {
			itens.add(new java.util.LinkedHashMap<>(Map.of("data", "2026-10-01", "descricao", "Item " + i, "valor", i * 1.5)));
		}
		central.roteiro(Resp.json(200, Map.of("texto", "Lançamentos do ano", "itens", itens)));
		String saida = exec("central_lancamentos", entrada("busca", "item", "ano", 2026));
		String[] partes = saida.split("\n\nDados: ", 2);
		assertThat(partes[0]).isEqualTo("Lançamentos do ano");
		assertThat(partes[1]).doesNotContain("… (cortado)");
		int corte = partes[1].lastIndexOf(" (");
		String json = partes[1].substring(0, corte);
		assertThat(json.codePointCount(0, json.length())).isLessThanOrEqualTo(6000);
		JsonNode mostrados = ServidorLoopback.JSON.readTree(json).get("itens");
		assertThat(mostrados.size()).isBetween(1, 4999);
		for (int i = 0; i < mostrados.size(); i++) {
			assertThat(mostrados.get(i).get("descricao").asString()).isEqualTo("Item " + i);
		}
		assertThat(partes[1].substring(corte + 2)).isEqualTo((5000 - mostrados.size()) + " itens não mostrados: refine a busca)");
	}
}
