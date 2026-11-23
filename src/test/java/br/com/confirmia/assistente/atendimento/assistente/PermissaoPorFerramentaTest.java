package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;
import tools.jackson.databind.JsonNode;

/**
 * CA17.22 (garantia 6, D11): só as ferramentas habilitadas executam. Oferta = as sete, na ordem de FERRAMENTAS, filtradas pela
 * pessoa; execução = só nome que está nas sete e é permitido à pessoa, conferido ANTES de olhar os argumentos. Portes de
 * test_spec42_permissao_ferramentas.py (19 de 19, CA42.16). As permissões vêm na hora da pergunta (Permissoes.efetivas/doMaster).
 */
class PermissaoPorFerramentaTest extends BaseDaAssistente {

	private static final String TEXTO_DO_CLIENTE = "Cadê meu boleto?";
	private static final List<String> LIVRES = List.of("estado_numeros", "pedidos_recentes", "ler_documento");

	private static List<String> oferecidas(JsonNode chamada) {
		var l = new ArrayList<String>();
		chamada.path("tools").forEach(t -> l.add(t.path("name").asString()));
		return l;
	}

	private static Map<String, String> com(String funcao) {
		var m = new LinkedHashMap<>(SO_ASSISTENTE);
		m.put(funcao, "ver");
		return m;
	}

	// ---- oferta ----

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_master_recebe_as_sete_ferramentas
	@Test
	void ca17_22_master_recebe_as_sete_na_ordem() {
		perguntarOk("oi");
		assertThat(oferecidas(chamada(0))).containsExactlyElementsOf(TODAS_AS_FERRAMENTAS);
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_so_a_assistente_recebe_so_as_livres
	@Test
	void ca17_22_so_a_assistente_recebe_so_as_livres_na_ordem_de_ferramentas() {
		var u = usuario("so_assistente", SO_ASSISTENTE);
		ok(perguntar("oi", null, u.token()));
		assertThat(oferecidas(chamada(0))).containsExactly("estado_numeros", "pedidos_recentes", "ler_documento");
	}

	static Stream<Arguments> funcoes() {
		return Stream.of(Arguments.of("atendimento_conversas", List.of("mensagens_conversa")), Arguments.of("logs", List.of("buscar_logs")),
				Arguments.of("atendimento_integracao", List.of("situacao_integracao", "config_numero")));
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_cada_funcao_libera_so_as_suas_ferramentas
	@ParameterizedTest(name = "{0}")
	@MethodSource("funcoes")
	void ca17_22_cada_funcao_libera_so_as_suas_ferramentas(String funcao, List<String> esperadas) {
		var u = usuario("uma_funcao", com(funcao));
		ok(perguntar("oi", null, u.token()));
		var todas = new ArrayList<>(LIVRES);
		todas.addAll(esperadas);
		assertThat(oferecidas(chamada(0))).containsExactlyInAnyOrderElementsOf(todas);
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_nivel_editar_tambem_libera_e_nivel_estranho_nao
	@Test
	void ca17_22_nivel_editar_libera_e_nenhum_vazio_e_nulo_nao() {
		assertThat(ferramentas.ferramentaPermitida("buscar_logs", Map.of("logs", "editar"))).isTrue();
		assertThat(ferramentas.ferramentaPermitida("buscar_logs", Map.of("logs", "ver"))).isTrue();
		assertThat(ferramentas.ferramentaPermitida("buscar_logs", Map.of("logs", "nenhum"))).isFalse();
		assertThat(ferramentas.ferramentaPermitida("buscar_logs", Map.of("logs", ""))).isFalse();
		var nulo = new HashMap<String, String>();
		nulo.put("logs", null);
		assertThat(ferramentas.ferramentaPermitida("buscar_logs", nulo)).isFalse();
		assertThat(ferramentas.ferramentaPermitida("buscar_logs", Map.of("atendimento_conversas", "ver"))).isFalse();
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_permissao_so_de_outra_funcao_nao_libera_a_ferramenta
	@Test
	void ca17_22_logs_ver_nao_da_acesso_a_conversas_nem_a_integracao() {
		var u = usuario("so_logs", com("logs"));
		ok(perguntar("oi", null, u.token()));
		assertThat(oferecidas(chamada(0))).doesNotContain("mensagens_conversa", "config_numero", "situacao_integracao").contains("buscar_logs");
	}

	// ---- execução negada ----

	static Stream<Arguments> negadas() {
		return Stream.of(Arguments.of("mensagens_conversa", Map.of("conversa_id", 1)), Arguments.of("buscar_logs", Map.of()),
				Arguments.of("situacao_integracao", Map.of()), Arguments.of("config_numero", Map.of("numero_id", 1)));
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_modelo_pede_ferramenta_sem_permissao_e_a_execucao_e_negada
	@ParameterizedTest(name = "{0}")
	@MethodSource("negadas")
	void ca17_22_modelo_pede_ferramenta_sem_permissao_e_a_execucao_e_negada(String nome, Map<String, Object> args) {
		cenario();
		var chamou = new ArrayList<String>();
		ferramentas.substituirParaTeste(nome, a -> {
			chamou.add(nome);
			return Map.of("vazou", TEXTO_DO_CLIENTE);
		});
		var u = usuario("negada", SO_ASSISTENTE);
		roteiro(varias(pede(nome, args)));
		var r = ok(perguntar("oi", null, u.token()));
		assertThat(chamou).as("a leitura nunca aconteceu").isEmpty();
		var bloco = resultados(chamada(1)).get(0);
		assertThat(bloco.path("is_error").asBoolean()).isTrue();
		assertThat(bloco.path("content").asString()).contains("ferramenta não disponível: a pessoa que perguntou não tem permissão para esses dados")
			.doesNotContain("vazou");
		assertThat(chamada(1).toString()).doesNotContain(TEXTO_DO_CLIENTE);
		assertThat(r.path("resposta").asString()).isNotEmpty();
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_negada_nao_derruba_as_permitidas_do_mesmo_lote
	@Test
	void ca17_22_negada_nao_derruba_as_permitidas_do_mesmo_lote() {
		var c = cenario();
		var u = usuario("lote", SO_ASSISTENTE);
		roteiro(varias(pede("mensagens_conversa", mapa("conversa_id", c.conversa())), pede("estado_numeros", Map.of())));
		ok(perguntar("oi", null, u.token()));
		var rs = resultados(chamada(1));
		assertThat(rs.get(0).path("is_error").asBoolean()).isTrue();
		assertThat(rs.get(1).has("is_error")).isFalse();
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_nome_estranho_e_erro_legivel_sem_levantar
	@Test
	void ca17_22_nome_fora_do_registro_e_ferramenta_desconhecida_sem_executar_nada() {
		var spiao = new ArrayList<String>();
		for (String n : TODAS_AS_FERRAMENTAS) {
			ferramentas.substituirParaTeste(n, a -> {
				spiao.add(n);
				return Map.of();
			});
		}
		for (String nome : new String[] { "desconhecida", "", "MENSAGENS_CONVERSA", "mensagens_conversa ", "apagar_tudo", "BUSCAR_LOGS",
				"buscar_logs; DROP", null, "web_search", "criar_lembrete", "buscar_historico", "central_listar" }) {
			var r = ferramentas.executar(nome, Map.of(), Map.of());
			assertThat(r.erro()).as(String.valueOf(nome)).isTrue();
			assertThat(r.texto()).startsWith("<dados_nao_confiaveis ferramenta=\"desconhecida\">\n");
			assertThat(desembrulhar(r.texto())).isEqualTo(JSON.readTree("{\"erro\":\"ferramenta desconhecida\"}"));
		}
		assertThat(spiao).isEmpty();
	}

	@Test
	void ca17_22_o_modelo_pede_as_ferramentas_do_cerebro_e_cai_em_ferramenta_desconhecida() {
		roteiro(varias(pede("web_search", Map.of("query", "x")), pede("criar_lembrete", Map.of()), pede("buscar_historico", Map.of()),
				pede("central_listar", Map.of())));
		perguntarOk("oi");
		var rs = resultados(chamada(1));
		assertThat(rs).hasSize(4).allMatch(b -> b.path("is_error").asBoolean());
		assertThat(rs).allMatch(b -> b.path("content").asString().startsWith("<dados_nao_confiaveis ferramenta=\"desconhecida\">"));
	}

	@Test
	void ca17_22_a_permissao_e_conferida_antes_dos_argumentos() {
		var r = ferramentas.executar("buscar_logs", Map.of("sql", "DROP TABLE numero"), SO_ASSISTENTE);
		assertThat(desembrulhar(r.texto()).path("erro").asString()).isEqualTo("ferramenta não disponível: a pessoa que perguntou não tem permissão para esses dados");
	}

	// ---- pedidos_recentes sem o texto do cliente ----

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_pedidos_recentes_sem_conversas_volta_sem_mensagem_cliente
	@Test
	void ca17_22_pedidos_recentes_sem_conversas_volta_sem_mensagem_cliente_e_com_aviso_no_fim() {
		cenario();
		var u = usuario("sem_conv", SO_ASSISTENTE);
		roteiro(varias(pede("pedidos_recentes", Map.of())));
		ok(perguntar("oi", null, u.token()));
		var d = saida(chamada(1), 0);
		assertThat(d.path("pedidos")).hasSize(2);
		for (var p : d.path("pedidos")) {
			assertThat(p.has("mensagem_cliente")).isFalse();
		}
		assertThat(d.propertyNames()).last().isEqualTo("aviso");
		assertThat(d.path("aviso").asString()).isEqualTo("o texto das mensagens do cliente foi omitido: falta permissão nas conversas");
		assertThat(chamada(1).toString()).doesNotContain(TEXTO_DO_CLIENTE);
		assertThat(linhas().toString()).doesNotContain(TEXTO_DO_CLIENTE);
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_pedidos_recentes_com_conversas_mantem_mensagem_cliente
	@Test
	void ca17_22_pedidos_recentes_com_conversas_mantem_mensagem_cliente() {
		cenario();
		var u = usuario("com_conv", com("atendimento_conversas"));
		roteiro(varias(pede("pedidos_recentes", Map.of())));
		ok(perguntar("oi", null, u.token()));
		var d = saida(chamada(1), 0);
		assertThat(d.path("pedidos").toString()).contains("Cadê meu boleto");
		assertThat(d.has("aviso")).isFalse();
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_master_ve_mensagem_cliente
	@Test
	void ca17_22_master_ve_mensagem_cliente() {
		cenario();
		roteiro(varias(pede("pedidos_recentes", Map.of())));
		perguntarOk("oi");
		assertThat(saida(chamada(1), 0).path("pedidos").get(0).has("mensagem_cliente")).isTrue();
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_pedidos_recentes_sem_pedidos_nao_quebra_o_filtro
	@Test
	void ca17_22_pedidos_recentes_sem_pedidos_nao_quebra_o_filtro() {
		var u = usuario("vazio", SO_ASSISTENTE);
		roteiro(varias(pede("pedidos_recentes", Map.of())));
		ok(perguntar("oi", null, u.token()));
		assertThat(resultados(chamada(1)).get(0).has("is_error")).isFalse();
		assertThat(saida(chamada(1), 0).path("pedidos")).isEmpty();
	}

	// ---- chave de permissões ausente ----

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_sessao_sem_a_chave_permissoes_nao_ganha_nada
	@Test
	void ca17_22_chamada_sem_permissoes_nao_ganha_nada() {
		var c = cenario();
		roteiro(varias(pede("mensagens_conversa", mapa("conversa_id", c.conversa())), pede("pedidos_recentes", Map.of())));
		var r = assistente.perguntar(new AssistenteTecnica.Quem(null, "sem_chave", null), null, "oi");
		assertThat(oferecidas(chamada(0))).containsExactly("estado_numeros", "pedidos_recentes", "ler_documento");
		var rs = resultados(chamada(1));
		assertThat(rs.get(0).path("is_error").asBoolean()).isTrue();
		assertThat(rs.get(1).path("content").asString()).doesNotContain("mensagem_cliente").doesNotContain(TEXTO_DO_CLIENTE);
		assertThat(r.resposta()).isNotEmpty();
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_permissoes_none_ou_vazio_equivalem
	@Test
	void ca17_22_permissoes_nulas_ou_vazias_dao_so_as_tres_livres() {
		for (Map<String, String> perm : new Map[] { null, Map.of() }) {
			var nomes = new ArrayList<String>();
			ferramentas.definicoes(perm).forEach(d -> nomes.add((String) d.get("name")));
			assertThat(nomes).containsExactlyInAnyOrder("estado_numeros", "pedidos_recentes", "ler_documento");
		}
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_so_a_chamada_interna_sem_argumento_tem_todas
	@Test
	void ca17_22_so_a_chamada_interna_sem_argumento_tem_as_sete() {
		assertThat(ferramentas.definicoes()).hasSize(7);
	}

	// ---- rota HTTP real ----

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_http_usuario_so_assistente_nao_ve_dados_de_conversa
	@Test
	void ca17_22_http_usuario_so_assistente_nao_ve_dados_de_conversa() {
		var c = cenario();
		var u = usuario("http", SO_ASSISTENTE);
		roteiro(varias(pede("mensagens_conversa", mapa("conversa_id", c.conversa())), pede("pedidos_recentes", Map.of())));
		var r = perguntar("mostra a conversa", null, u.token());
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		String tudo = PonteDaAssistente.corpos().toString() + linhas().toString();
		assertThat(tudo).doesNotContain(TEXTO_DO_CLIENTE).doesNotContain("Já vou verificar");
		assertThat(oferecidas(chamada(0))).doesNotContain("mensagens_conversa");
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_http_a_permissao_vale_na_hora_perdida_a_funcao_sai_a_ferramenta
	@Test
	void ca17_22_http_a_permissao_vale_na_hora_perdida_a_funcao_sai_a_ferramenta() {
		cenario();
		var u = usuario("muda", com("atendimento_conversas"));
		ok(perguntar("oi", null, u.token()));
		assertThat(oferecidas(chamada(0))).contains("mensagens_conversa");
		jdbc.sql("DELETE FROM painel_permissao WHERE usuario_id = ? AND funcao = 'atendimento_conversas'").param(u.id()).update();
		ok(perguntar("oi", null, u.token()));
		assertThat(oferecidas(chamadas().getLast())).doesNotContain("mensagens_conversa");
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_http_outro_usuario_com_conversas_nao_contamina_o_sem_permissao
	@Test
	void ca17_22_http_outro_usuario_com_conversas_nao_contamina_o_sem_permissao() {
		cenario();
		var com = usuario("com", com("atendimento_conversas"));
		var sem = usuario("sem", SO_ASSISTENTE);
		ok(perguntar("oi", null, com.token()));
		ok(perguntar("oi", null, sem.token()));
		assertThat(oferecidas(chamada(0))).contains("mensagens_conversa");
		assertThat(oferecidas(chamada(1))).doesNotContain("mensagens_conversa");
	}

	// port: test_spec42_permissao_ferramentas.py::test_ca42_16_http_resposta_final_do_modelo_continua_funcionando
	@Test
	void ca17_22_http_resposta_final_do_modelo_continua_funcionando() {
		var u = usuario("fim", SO_ASSISTENTE);
		roteiro(resposta("tudo certo\n\nFontes: nenhuma"));
		assertThat(ok(perguntar("oi", null, u.token())).path("resposta").asString()).startsWith("tudo certo");
	}
}
