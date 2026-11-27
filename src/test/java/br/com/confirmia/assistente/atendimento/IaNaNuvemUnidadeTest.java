package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.canal.LogDeTeste;
import tools.jackson.databind.JsonNode;

/** CA12.24 e CA12.25 (unidade): montarSystem, montarMensagens, parametros, interpretar e erroHttp contra o Python (oraculo-12b.json). */
class IaNaNuvemUnidadeTest {

	static ConfigDoAtendimento.Config config(JsonNode c) {
		return new ConfigDoAtendimento.Config(1L, "real", null, null, 8, 120, 30, "{}", "America/Sao_Paulo", 20, 10, null, 20,
				"Vou verificar os detalhes com atenção e já te retorno.", null, texto(c, "ia_instrucoes"), texto(c, "ia_base"),
				texto(c, "ia_modelo"), null, null, null, null, null);
	}

	private static String texto(JsonNode c, String campo) {
		return c.get(campo) == null || c.get(campo).isNull() ? null : c.get(campo).asString();
	}

	static Stream<String> nomesDosCasos() {
		return Oraculo12b.linhas("parametros").stream().map(c -> c.get("nome").asString());
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> pedido(JsonNode caso) {
		return (Map<String, Object>) Oraculo12b.objeto(caso.get("pedido"));
	}

	private static JsonNode caso(String nome) {
		return Oraculo12b.linhas("parametros").stream().filter(c -> c.get("nome").asString().equals(nome)).findFirst().orElseThrow();
	}

	// port: test_spec12_nuvem.py::test_parametros_* (byte a byte, D4)
	@ParameterizedTest(name = "{0}")
	@MethodSource("nomesDosCasos")
	void ca12_24_parametros_saem_byte_a_byte_como_no_python(String nome) {
		JsonNode c = caso(nome);
		Map<String, Object> p = IaNaNuvem.parametros(pedido(c), config(c.get("config")));
		String esperado = Oraculo12b.JSON.writeValueAsString(c.get("parametros"));
		assertThat(Oraculo12b.JSON.writeValueAsString(p)).isEqualTo(esperado);
	}

	// port: test_spec12_nuvem.py::test_system_tem_regras_instrucoes_e_base_com_cache
	@Test
	void ca12_24_system_tem_tres_blocos_e_os_dois_ultimos_levam_cache() {
		var system = IaNaNuvem.montarSystem(config(caso("base").get("config")));
		assertThat(system).hasSize(3);
		assertThat(system.get(0)).isEqualTo(Map.of("type", "text", "text", IaNaNuvem.REGRAS));
		assertThat(system.get(1)).containsEntry("cache_control", Map.of("type", "ephemeral"));
		assertThat(system.get(2)).containsEntry("cache_control", Map.of("type", "ephemeral"));
		assertThat(IaNaNuvem.REGRAS).isEqualTo(Oraculo12b.secao("regras").asString());
	}

	@Test
	void ca12_24_base_vazia_usa_sem_base_e_instrucoes_vazias_usam_sem_instrucoes() {
		var c = Oraculo12b.secao("constantes");
		assertThat(IaNaNuvem.SEM_BASE).isEqualTo(c.get("SEM_BASE").asString());
		assertThat(IaNaNuvem.SEM_INSTRUCOES).isEqualTo(c.get("SEM_INSTRUCOES").asString());
		assertThat(IaNaNuvem.MAX_TOKENS).isEqualTo(2048);
		assertThat(IaNaNuvem.MODELO_PADRAO).isEqualTo("claude-sonnet-5");
		var vazio = IaNaNuvem.montarSystem(config(caso("sem_nada").get("config")));
		assertThat((String) vazio.get(1).get("text")).contains(IaNaNuvem.SEM_INSTRUCOES);
		assertThat((String) vazio.get(2).get("text")).contains(IaNaNuvem.SEM_BASE);
	}

	@Test
	void ca12_24_o_escape_e_so_de_e_comercial_menor_e_maior_nessa_ordem_e_nunca_dobra() {
		var msgs = IaNaNuvem.montarMensagens(pedido(caso("escape_ordem")));
		String texto = (String) lista(msgs.getFirst().get("content")).getFirst().get("text");
		assertThat(texto).contains("&amp;amp; &amp;lt; &amp;gt; &amp;#60; &amp;");
		var tag = IaNaNuvem.montarMensagens(pedido(caso("nome_com_tag")));
		assertThat((String) lista(tag.getFirst().get("content")).getFirst().get("text"))
				.contains("Nome do cliente no WhatsApp: &lt;script&gt;alert(1)&lt;/script&gt; &amp; Cia").doesNotContain("<script>");
	}

	@Test
	void ca12_24_novas_do_cliente_levam_nova_sim_e_nenhum_telefone_vai_ao_prompt() {
		var c = caso("autores");
		String texto = (String) lista(IaNaNuvem.montarMensagens(pedido(c)).getFirst().get("content")).getFirst().get("text");
		assertThat(texto).contains("autor=\"cliente\" tipo=\"texto\" enviada_em=\"2026-10-12T10:00:00-03:00\" nova=\"sim\">pergunta nova 1");
		assertThat(texto).contains("autor=\"atendente\"").contains("autor=\"ia\"").doesNotContain("pergunta antiga</mensagem> nova");
		assertThat(texto).doesNotContain("5542999990001").doesNotContain("5500000000021");
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> lista(Object o) {
		return (List<Map<String, Object>>) o;
	}

	// port: test_spec12_nuvem.py::test_ferramenta_decidir_e_a_unica
	@Test
	void ca12_38_o_schema_da_ferramenta_decidir_e_o_do_python() {
		assertThat(Oraculo12b.JSON.writeValueAsString(IaNaNuvem.FERRAMENTA))
				.isEqualTo(Oraculo12b.JSON.writeValueAsString(Oraculo12b.secao("ferramenta")));
	}

	static Stream<JsonNode> interpretacoes() {
		return Oraculo12b.linhas("interpretar").stream();
	}

	// port: test_spec12_nuvem.py::test_interpretar_*
	@ParameterizedTest(name = "{0}")
	@MethodSource("nomesDeInterpretar")
	void ca12_25_interpretar_igual_ao_python(String nome) {
		JsonNode c = interpretacoes().filter(x -> x.get("nome").asString().equals(nome)).findFirst().orElseThrow();
		var corpo = Oraculo12b.JSON.createObjectNode();
		corpo.put("stop_reason", c.get("stop_reason").asString());
		corpo.set("content", c.get("blocos"));
		Resultado r = IaNaNuvem.interpretar(corpo, "pid-12b-0001");
		JsonNode e = c.get("resultado");
		assertThat(r.acao()).isEqualTo(e.get("acao").isNull() ? null : e.get("acao").asString());
		assertThat(r.erro()).isEqualTo(e.get("erro").isNull() ? null : e.get("erro").asString());
		assertThat(r.httpStatus()).isEqualTo(e.get("http_status").isNull() ? null : e.get("http_status").asInt());
		assertThat(r.motivo()).isEqualTo(e.get("motivo").isNull() ? null : e.get("motivo").asString());
		assertThat(r.mensagemCliente()).isEqualTo(e.get("mensagem_cliente").isNull() ? null : e.get("mensagem_cliente").asString());
		assertThat(r.detalhe()).isEqualTo(e.get("detalhe").isNull() ? null : e.get("detalhe").asString());
	}

	static Stream<String> nomesDeInterpretar() {
		return interpretacoes().map(c -> c.get("nome").asString());
	}

	// port: test_spec12_nuvem.py::test_erro_http_*
	@Test
	void ca12_25_erro_http_por_faixa() {
		for (JsonNode l : Oraculo12b.linhas("erro_http")) {
			assertThat(IaNaNuvem.erroHttp(l.get(0).asInt())).as("HTTP " + l.get(0)).isEqualTo(l.get(1).asString());
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {401, 529, 302})
	void ca12_25_erro_http_exemplos_da_spec(int status) {
		assertThat(IaNaNuvem.erroHttp(status)).isEqualTo(status == 401 ? "http_4xx" : status == 529 ? "http_5xx" : "http_inesperado");
	}

	@Test
	void ca12_25_interpretar_nao_loga_nada() {
		try (var log = new LogDeTeste()) {
			var corpo = Oraculo12b.JSON.createObjectNode();
			corpo.put("stop_reason", "end_turn");
			corpo.putArray("content").addObject().put("type", "text").put("text", "SEGREDO-DO-CLIENTE");
			IaNaNuvem.interpretar(corpo, "pid");
			assertThat(log.tudo()).doesNotContain("SEGREDO-DO-CLIENTE");
		}
	}
}
