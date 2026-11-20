package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.2 (D2, D3, agentes.py:471-490): o pedido que a Anthropic falsa recebe: cabeçalhos, corpo, ferramentas na ordem fixa,
 * effort, tipo do web_search e a janela com a mensagem nova carimbada por último.
 */
@Timeout(120)
class PedidoNaAnthropicTest extends BaseDoCerebro {

	private static final List<String> AS_CINCO = List.of("web_search", "criar_lembrete", "listar_lembretes",
			"cancelar_lembrete", "buscar_historico");

	// port: test_chamada_usa_system_modelo_tools_e_memoria_do_jid (a parte do pedido)
	@Test
	void ca10_2_pedido_com_cabecalhos_corpo_system_e_ferramentas_na_ordem() {
		conversaCom(CLIENTE, agenteTres(SONNET));
		falar(CLIENTE, "oi");
		var pedidos = claude.pedidos();
		assertThat(pedidos).hasSize(1);
		var p = pedidos.getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/v1/messages");
		assertThat(p.header("x-api-key")).isEqualTo(AnthropicFalsa.CHAVE);
		assertThat(p.header("anthropic-version")).isEqualTo("2023-06-01");
		assertThat(p.header("content-type")).startsWith("application/json");
		var j = p.json();
		assertThat(j.get("model").asString()).isEqualTo(SONNET);
		assertThat(j.get("max_tokens").asInt()).isEqualTo(4000);
		assertThat(j.get("cache_control").toString()).isEqualTo("{\"type\":\"ephemeral\"}");
		assertThat(j.get("system").isArray()).isTrue();
		assertThat(j.get("system")).hasSize(1);
		assertThat(j.get("system").get(0).get("type").asString()).isEqualTo("text");
		assertThat(j.get("system").get(0).get("cache_control").toString()).isEqualTo("{\"type\":\"ephemeral\"}");
		assertThat(j.get("system").get(0).get("text").asString()).startsWith("PROMPT-DO-AGENTE");
		assertThat(j.get("output_config").toString()).isEqualTo("{\"effort\":\"low\"}");
		assertThat(nomesDasTools(p)).isEqualTo(AS_CINCO);
		assertThat(j.has("stream")).isFalse();
		assertThat(j.get("messages")).hasSize(1);
		assertThat(j.get("messages").get(0).get("role").asString()).isEqualTo("user");
		assertThat(j.get("messages").get(0).get("content").asString()).isEqualTo(carimbo() + " oi");
	}

	@ParameterizedTest
	@CsvSource({ "claude-haiku-4-5,false", "claude-sonnet-4-5-20250929,false", "claude-haiku-5-5,false", "claude-sonnet-4-5,false",
			"claude-sonnet-5,true", "claude-opus-4-5,true", "claude-opus-5-5,true", "modelo-falso,true", "claude-sonnet-4-6,true" })
	void ca10_2_effort_low_ausente_para_haiku_e_sonnet_4_5(String modelo, boolean temEffort) {
		conversaCom(CLIENTE, agenteTres(modelo));
		falar(CLIENTE, "oi");
		var j = claude.pedidos().getFirst().json();
		if (temEffort) {
			assertThat(j.get("output_config").toString()).isEqualTo("{\"effort\":\"low\"}");
		}
		else {
			assertThat(j.has("output_config")).isFalse();
		}
	}

	@ParameterizedTest
	@CsvSource({ "claude-haiku-4-5,web_search_20250305", "claude-opus-4-5,web_search_20250305", "claude-sonnet-4-5-20250929,web_search_20250305",
			"claude-sonnet-5,web_search_20260209", "claude-opus-4-6,web_search_20260209", "claude-opus-5-5,web_search_20260209",
			"modelo-falso,web_search_20260209" })
	void ca10_2_tipo_do_web_search_pelo_modelo(String modelo, String tipo) {
		conversaCom(CLIENTE, agenteCom(modelo, "[\"web_search\"]"));
		falar(CLIENTE, "oi");
		var tool = claude.pedidos().getFirst().json().get("tools").get(0);
		assertThat(tool.get("type").asString()).isEqualTo(tipo);
		assertThat(tool.get("name").asString()).isEqualTo("web_search");
		assertThat(tool.get("max_uses").asInt()).isEqualTo(3);
		assertThat(tool.get("user_location").toString())
			.isEqualTo("{\"type\":\"approximate\",\"country\":\"BR\",\"timezone\":\"America/Sao_Paulo\"}");
	}

	// port: test_agente_sem_ferramentas_nao_manda_tools
	@ParameterizedTest
	@ValueSource(strings = { "[]", "", "[\"nao_existe\"]", "{}", "\"web_search\"", "null", "42", "[1,2]", "[null]" })
	void ca10_2_agente_sem_ferramenta_valida_nao_manda_tools(String json) {
		conversaCom(CLIENTE, agenteCom("claude-sonnet-5", json));
		falar(CLIENTE, "oi");
		assertThat(claude.pedidos().getFirst().json().has("tools")).isFalse();
		assertThat(ultimaResposta()).isEqualTo("resposta do agente");
	}

	@Test
	void ca10_2_ordem_fixa_do_registro_qualquer_que_seja_a_do_agente() {
		conversaCom(CLIENTE, agenteCom("claude-sonnet-5", "[\"historico\",\"lembretes\",\"web_search\"]"));
		falar(CLIENTE, "oi");
		assertThat(nomesDasTools(claude.pedidos().getFirst())).isEqualTo(AS_CINCO);
	}

	@Test
	void ca10_2_so_lembretes_ou_so_historico_ou_so_busca() {
		conversaCom(CLIENTE, agenteCom("claude-sonnet-5", "[\"lembretes\"]"));
		conversaCom(TERCEIRO, agenteCom("claude-sonnet-5", "[\"historico\"]"));
		conversaCom(HUMANO, agenteCom("claude-sonnet-5", "[\"web_search\", \"web_search\"]"));
		falar(CLIENTE, "oi");
		falar(TERCEIRO, "oi");
		falar(HUMANO, "oi");
		var pedidos = claude.pedidos();
		assertThat(nomesDasTools(pedidos.get(0))).containsExactly("criar_lembrete", "listar_lembretes", "cancelar_lembrete");
		assertThat(nomesDasTools(pedidos.get(1))).containsExactly("buscar_historico");
		assertThat(nomesDasTools(pedidos.get(2))).containsExactly("web_search");
	}

	@Test
	void ca10_2_esquema_das_ferramentas_de_cliente() {
		conversaCom(CLIENTE, agenteTres("claude-sonnet-5"));
		falar(CLIENTE, "oi");
		var tools = claude.pedidos().getFirst().json().get("tools");
		var criar = tools.get(1);
		assertThat(criar.get("input_schema").get("required").toString()).isEqualTo("[\"quando\",\"texto\"]");
		assertThat(criar.get("input_schema").get("properties").propertyNames()).containsExactly("quando", "texto");
		assertThat(tools.get(2).get("input_schema").get("properties").size()).isZero();
		assertThat(tools.get(3).get("input_schema").get("required").toString()).isEqualTo("[\"id\"]");
		assertThat(tools.get(3).get("input_schema").get("properties").get("id").get("type").asString()).isEqualTo("integer");
		var busca = tools.get(4).get("input_schema");
		assertThat(busca.get("required").toString()).isEqualTo("[\"termos\"]");
		assertThat(busca.get("properties").get("limite").get("minimum").asInt()).isEqualTo(1);
		assertThat(busca.get("properties").get("limite").get("maximum").asInt()).isEqualTo(10);
		for (var t : tools.get(0).propertyNames()) {
			assertThat(t).isNotEqualTo("input_schema"); // a ferramenta de servidor não tem esquema de cliente
		}
	}

	// port: test_historico_alterna_e_comeca_por_user (a janela e a mensagem nova no pedido)
	@Test
	void ca10_2_messages_traz_a_janela_e_a_mensagem_nova_carimbada_por_ultimo() {
		long c = conversaCom(CLIENTE, agenteTres("claude-sonnet-5"));
		mensagem(c, "user", "u0");
		mensagem(c, "assistant", "a0");
		mensagem(c, "user", "u1");
		mensagem(c, "assistant", "a1");
		falar(CLIENTE, "nova");
		var m = mensagensDe(claude.pedidos().getFirst());
		assertThat(m).hasSize(5);
		var papeis = new java.util.ArrayList<String>();
		m.forEach(x -> papeis.add(x.get("role").asString()));
		assertThat(papeis).containsExactly("user", "assistant", "user", "assistant", "user");
		assertThat(m.get(0).get("content").asString()).isEqualTo("u0");
		assertThat(m.get(3).get("content").asString()).isEqualTo("a1");
		assertThat(m.get(4).get("content").asString()).isEqualTo(carimbo() + " nova");
	}

	@Test
	void ca10_2_janela_que_comeca_por_assistant_perde_o_assistant_inicial() {
		long c = conversaCom(CLIENTE, agenteTres("claude-sonnet-5"));
		mensagem(c, "assistant", "orfa");
		mensagem(c, "user", "u0");
		mensagem(c, "assistant", "a0");
		falar(CLIENTE, "nova");
		var m = mensagensDe(claude.pedidos().getFirst());
		assertThat(m).hasSize(3);
		assertThat(m.get(0).get("role").asString()).isEqualTo("user");
		assertThat(m.get(0).get("content").asString()).isEqualTo("u0");
	}

	@Test
	void ca10_2_uma_mensagem_so_uma_chamada_sem_tool_use() {
		conversaCom(CLIENTE, agenteTres("claude-sonnet-5"));
		claude.roteiro("claude-sonnet-5", Resposta.texto("olá"));
		falar(CLIENTE, "oi");
		assertThat(claude.pedidos()).hasSize(1);
		assertThat(textosEnviados()).containsExactly("olá");
	}

	@Test
	void ca10_2_mensagem_com_unicode_e_aspas_vai_inteira_no_corpo() {
		conversaCom(CLIENTE, agenteTres("claude-sonnet-5"));
		String texto = "ação \"aspas\" \\ barra 日本語 עברית 😀 ‮";
		falar(CLIENTE, texto);
		var ultima = ultimaMensagem(claude.pedidos().getFirst()).get("content").asString();
		assertThat(ultima).isEqualTo(carimbo() + " " + texto.strip());
	}
}
