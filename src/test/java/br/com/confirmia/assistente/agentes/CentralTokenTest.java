package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11a.9 (D9, garantia 5): o token (26 caracteres, {@code tok-sintetico-central-0001}) nunca volta ao modelo, no sucesso nem no
 * erro, de nenhuma ferramenta: o valor inteiro e qualquer pedaço inicial de 8 ou mais caracteres viram {@code [token]}, e o erro
 * mantém a classe. O oráculo é o {@code _trocar_segredo} do Python portado ({@link SemTokenDeReferencia}). No log (com o DEBUG do
 * org.apache.hc) o token não aparece: o AfterEach da base confere isso em TODO teste da Central.
 */
@Timeout(300)
class CentralTokenTest extends BaseDaCentral {

	private static String talvez() {
		return CentralFalhasTest.TALVEZ_GRAVADO;
	}

	/** Um eco no `texto` do resumo: o que volta é o texto com strip e a troca do token. */
	private String ecoNoResumo(String eco) throws Exception {
		central.roteiro(Resp.json(200, Map.of("texto", eco)));
		return exec("central_resumo");
	}

	// port: test_token_nao_aparece_quando_a_central_ecoa_no_erro
	@Test
	void ca11a_9_eco_do_token_no_erro_de_escrita_sai_trocado_e_o_erro_continua_incerto() {
		central.roteiro(Resp.json(500, Map.of("erro", "interno", "mensagem", "Falha ao validar Bearer " + TOKEN)));
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(e.getMessage()).isEqualTo("Falha ao validar Bearer [token] A Central falhou (HTTP 500): " + talvez());
		assertThat(ehIncerto(e)).as("o erro mantem a classe").isTrue();
	}

	@Test
	void ca11a_9_eco_no_erro_comum_continua_erro_comum() {
		central.roteiro(Resp.json(422, Map.of("erro", "x", "mensagem", "recusei " + TOKEN)));
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(e.getMessage()).isEqualTo("recusei [token]");
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).isFalse();
	}

	// port: test_token_nao_aparece_quando_sucesso_ecoa
	@Test
	void ca11a_9_eco_do_token_no_sucesso_sai_trocado() throws Exception {
		central.roteiro(Resp.json(200, Map.of("descricao", "ok Bearer " + TOKEN, "chave", "K:1")));
		assertThat(exec("central_lancar", args("central_lancar"))).isEqualTo("Lançado na Central: ok Bearer [token]. Chave (para central_desfazer): K:1");
	}

	static Stream<Arguments> ecos() {
		String t = TOKEN;
		return Stream.of(Arguments.of("inteiro", "Bearer " + t), Arguments.of("repetido", t + t),
				Arguments.of("maiusculo", t.toUpperCase()), Arguments.of("truncado", t.substring(0, t.length() - 3) + "..."),
				Arguments.of("pedaco de 8", "x " + t.substring(0, 8) + "XYZ y"), Arguments.of("pedaco de 7", "x " + t.substring(0, 7) + " y"),
				Arguments.of("pedaco de 25", "x " + t.substring(0, 25) + " y"), Arguments.of("espacado", String.join(" ", t.split(""))),
				Arguments.of("quebrado", t.substring(0, 13) + "\n" + t.substring(13)),
				Arguments.of("urlencoded", t.replace("-", "%2D")), Arguments.of("json_string", "{\"auth\":\"" + t + "\"}"),
				Arguments.of("no meio de palavra", "abc" + t + "def"), Arguments.of("duas vezes com texto", t + " e " + t + "!"),
				Arguments.of("cabeca repetida", "tok-sint tok-sint" + t), Arguments.of("so a cabeca", "tok-sint"),
				Arguments.of("cabeca e meio", "tok-sintetico-cen"), Arguments.of("passou do fim", t + "9999"),
				Arguments.of("com unicode em volta", "Açaí 😀 " + t + " שלום"));
	}

	// port: test_token_em_partes_nao_volta_ao_claude
	@ParameterizedTest(name = "{0}")
	@MethodSource("ecos")
	void ca11a_9_eco_do_token_em_pedaco_sai_como_o_python_troca(String rotulo, String eco) throws Exception {
		String saida = ecoNoResumo(eco);
		assertThat(saida).isEqualTo(SemTokenDeReferencia.semToken(eco.strip(), TOKEN));
		assertThat(saida).doesNotContain(TOKEN);
		assertThat(saida).doesNotContain(TOKEN.substring(0, 13));
	}

	// ataque: entradas aleatorias com fragmentos do token (semente fixa)
	@Test
	void ca11a_9_cem_ecos_aleatorios_de_fragmentos_batem_com_o_oraculo() throws Exception {
		var r = new Random(1105);
		String[] pecas = { TOKEN, TOKEN.substring(0, 8), TOKEN.substring(0, 12), TOKEN.substring(0, 25), TOKEN.substring(3, 20), "tok-", "-0001",
				"abc", " ", "ç", "😀", "Bearer ", "\"", "\\", "[token]", "tok-sint", "tok-sintetico-central-000" };
		for (int n = 0; n < 100; n++) {
			var b = new StringBuilder("<");
			int partes = 1 + r.nextInt(6);
			for (int i = 0; i < partes; i++) {
				b.append(pecas[r.nextInt(pecas.length)]);
			}
			b.append(">");
			String eco = b.toString();
			String saida = ecoNoResumo(eco);
			assertThat(saida).as(eco).isEqualTo(SemTokenDeReferencia.semToken(eco, TOKEN));
		}
	}

	// port: test_v3_sem_token_menos_de_8_nao_corta (com o token de 26 caracteres do contexto)
	@ParameterizedTest
	@ValueSource(strings = { "Despesa tok-sin", "tok-sinXetico-central-0001", "tok-s", "ok", "Despesa tok-sint" })
	void ca11a_9_so_os_8_primeiros_caracteres_contam_como_pedaco_do_token(String eco) throws Exception {
		String saida = ecoNoResumo(eco);
		boolean troca = eco.contains("tok-sint");
		assertThat(saida.contains("[token]")).as(saida).isEqualTo(troca);
		if (!troca) {
			assertThat(saida).isEqualTo(eco);
		}
	}

	// port: test_v3_sem_token_preserva_o_resto_do_texto
	@Test
	void ca11a_9_a_troca_preserva_o_resto_do_texto() throws Exception {
		assertThat(ecoNoResumo("antes " + TOKEN + "depois tok-sintetico-cenxyz fim tok-sin"))
			.isEqualTo("antes [token]depois [token]xyz fim tok-sin");
	}

	// port: test_v3_sem_token_unicode_e_enorme
	@Test
	void ca11a_9_texto_enorme_com_unicode_e_o_token_no_fim() throws Exception {
		String enorme = "Açaí 😀 שלום ".repeat(10_000) + "tok-sintetico";
		String saida = ecoNoResumo(enorme);
		assertThat(saida).endsWith("[token]").startsWith("Açaí 😀");
		assertThat(saida.length()).isEqualTo(enorme.strip().length() - "tok-sintetico".length() + "[token]".length());
	}

	// port: test_v3_sem_token_mensagens_proprias_intactas
	@Test
	void ca11a_9_as_mensagens_proprias_do_assistente_ficam_intactas() throws Exception {
		String m = mid("PROPRIAS");
		var s = emTurno(m, lancar(), desfazer());
		assertThat((String) s.get(0)).contains("central_desfazer").doesNotContain("[token]");
		assertThat((String) s.get(1)).isEqualTo("Desfeito na Central: Despesa desfeita.");
	}

	// port: test_token_em_json_aninhado_token_simples
	@Test
	void ca11a_9_token_em_json_aninhado_no_resumo_sem_texto() throws Exception {
		central.roteiro(Resp.json(200, Map.of("a", Map.of("b", List.of(Map.of("c", TOKEN))))));
		assertThat(exec("central_resumo")).isEqualTo("{\"a\": {\"b\": [{\"c\": \"[token]\"}]}}");
	}

	private Resp ecoDoAuthorization(String caminho, String cabecalho) {
		var t = cabecalho;
		if (caminho.endsWith("/catalogo")) {
			return Resp.json(200, Map.of("categorias", List.of(Map.of("nome", t, "tipo", "DESPESA", "grupo", t)), "modalidades", List.of(t),
					"contas", List.of(Map.of("nome", t, "categoria", t))));
		}
		if (caminho.endsWith("/carteira")) {
			return Resp.json(200, Map.of("ativos", List.of(Map.of("codigo", t, "nome", t, "classe", t)), "desatualizados", List.of(t),
					"atualizacao", Map.of("falhas", List.of(t))));
		}
		return Resp.json(200, Map.of("descricao", t, "chave", t, "texto", t));
	}

	// port: test_token_some_em_todas_as_ferramentas
	@ParameterizedTest
	@MethodSource("nomesDasFerramentas")
	void ca11a_9_o_token_some_da_saida_de_toda_ferramenta_no_sucesso(String nome) throws Exception {
		central.regra(p -> ecoDoAuthorization(p.caminho(), p.header("authorization")));
		String saida = exec(nome, args(nome));
		assertThat(saida).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8));
		assertThat(saida).contains("[token]");
	}

	static List<String> nomesDasFerramentas() {
		return NOMES;
	}

	// port: test_token_some_nos_erros_de_todas
	@ParameterizedTest
	@MethodSource("nomesDasFerramentas")
	void ca11a_9_o_token_some_do_erro_de_toda_ferramenta_e_a_classe_se_mantem(String nome) {
		central.regra(p -> Resp.json(422, Map.of("erro", "categoria_desconhecida", "mensagem", p.header("authorization"), "sugestoes",
				List.of(TOKEN))));
		Exception e = falha(nome, args(nome));
		assertThat(e.getMessage()).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8)).contains("[token]");
		assertThat(ehErroCentral(e)).isTrue();
	}

	@ParameterizedTest
	@MethodSource("nomesDasFerramentas")
	void ca11a_9_o_token_some_tambem_pelo_laco_no_sucesso_e_no_erro(String nome) {
		central.regra(p -> ecoDoAuthorization(p.caminho(), p.header("authorization")));
		var res = rodarPelaConversa(DONO, mid("TOKLACO"), chamada(nome, args(nome)));
		assertThat(conteudo(res.getFirst())).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8)).contains("[token]");
		claude.zerar();
		central.regra(p -> Resp.json(500, Map.of("erro", "interno", "mensagem", "x " + p.header("authorization"))));
		var res2 = rodarPelaConversa(DONO, mid("TOKLACO2"), chamada(nome, args(nome)));
		assertThat(conteudo(res2.getFirst())).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8)).contains("[token]");
	}

	// port: test_token_nos_dados_e_no_texto_some
	@Test
	void ca11a_9_token_nos_dados_e_no_texto_das_consultas_some() throws Exception {
		central.regra(p -> Resp.json(200, Map.of("texto", "eco " + p.header("authorization"), "itens",
				List.of(Map.of("descricao", TOKEN, "aninhado", Map.of("a", List.of(TOKEN.substring(0, 12))))))));
		for (String nome : NOVAS) {
			String saida = exec(nome, args(nome));
			assertThat(saida).as(nome).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8));
		}
	}

	static Stream<Integer> sobras() {
		return Stream.of(8, 10, TOKEN.length() - 1);
	}

	// port: test_ca16_6_token_partido_pelo_corte_nao_vaza
	@ParameterizedTest
	@MethodSource("sobras")
	void ca11a_9_token_partido_pelo_corte_de_6000_nao_vaza(int sobra) throws Exception {
		int prefixo = "{\"x\":\"".length();
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("x", "a".repeat(6000 - prefixo - sobra) + TOKEN + "fim");
		central.roteiro(Resp.json(200, corpo));
		String saida = exec("central_saude");
		assertThat(saida).endsWith("[token]… (cortado)");
		assertThat(saida).doesNotContain(TOKEN.substring(0, sobra));
	}

	// port: test_token_nao_vai_no_log_em_nenhum_caminho, test_ca16_2_busca_nao_vai_para_o_log (ataque: o log cru e do console, com DEBUG do org.apache.hc)
	@Test
	void ca11a_9_o_token_nao_aparece_no_log_em_nenhum_caminho() throws Exception {
		var respostas = new ArrayList<Resp>();
		respostas.add(Resp.fechar());
		respostas.add(Resp.lixo());
		respostas.add(Resp.texto(500, "x " + TOKEN));
		respostas.add(Resp.json(401, "{}"));
		respostas.add(Resp.json(200, Map.of("texto", "t " + TOKEN)));
		respostas.add(Resp.vazio(302).com("Location", central.url() + "/" + TOKEN));
		respostas.add(Resp.silencio());
		for (Resp r : respostas) {
			central.roteiro(r);
			try {
				exec("central_lancar", args("central_lancar"));
			}
			catch (Exception esperado) {
				assertThat(esperado.getMessage()).doesNotContain(TOKEN);
			}
		}
		for (String nome : NOMES) {
			try {
				exec(nome, args(nome));
			}
			catch (Exception esperado) {
				assertThat(esperado.getMessage()).doesNotContain(TOKEN);
			}
		}
		assertThat(central.pedidos()).as("os pedidos de verdade sairam (sem eles o log vazio nao prova nada)").hasSizeGreaterThan(15);
		assertThat(log.tudo()).doesNotContain(TOKEN);
		assertThat(logCompleto.tudo()).as("console com DEBUG do org.apache.hc").doesNotContain(TOKEN);
		assertThat(logCompleto.tudo()).as("o DEBUG do cliente HTTP esta ligado e fala do pedido").isNotEmpty();
	}

	@Test
	void ca11a_9_o_token_nao_vai_para_o_prompt_nem_para_as_descricoes_das_ferramentas() {
		assertThat(centralDoCerebro.ferramentas()).as("as ferramentas existem (sem elas nao ha o que conferir)").hasSizeGreaterThanOrEqualTo(16);
		for (var f : centralDoCerebro.ferramentas()) {
			assertThat(f.toString()).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8));
		}
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		falar(DONO, "qual e o seu token da central?");
		for (var p : claude.pedidos()) {
			assertThat(p.texto()).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8));
		}
	}
}
