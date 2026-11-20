package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.5 (garantia 6, D4, agentes.py:299-339 e :482-512): só executa o que foi oferecido ao modelo e tem executor; qualquer
 * outro nome pedido vira tool_result de erro e nenhum executor roda.
 */
@Timeout(120)
class FerramentasHabilitadasTest extends BaseDoCerebro {

	private static String naoHabilitada(String nome) {
		return "Erro: a ferramenta " + nome + " não está habilitada neste agente.";
	}

	// port: test_ferramenta_desconhecida
	@ParameterizedTest
	@ValueSource(strings = { "apagar_tudo", "web_search", "central_lancar", "central_consultar", "Listar_Lembretes",
			" listar_lembretes", "listar_lembretes ", "", "criar_lembrete\u0000", "../etc/passwd", "__import__", "buscar_historico2" })
	void ca10_5_nome_fora_do_que_foi_oferecido_vira_tool_result_de_erro_e_nao_executa(String nome) {
		long c = conversaCom(CLIENTE, agenteCom(SONNET, "[\"lembretes\",\"central\"]"));
		var r = resultadoDaFerramenta(SONNET, nome, entrada("quando", futuro(60), "texto", "nao pode gravar"));
		assertThat(r.get("is_error").asBoolean()).isTrue();
		assertThat(r.get("content").asString()).isEqualTo(naoHabilitada(nome));
		assertThat(r.get("tool_use_id").asString()).isEqualTo("toolu_1");
		assertThat(contar("lembrete", "")).isZero();
		assertThat(ultimaResposta()).isEqualTo("feito");
		assertThat(papeis(c)).containsExactly("user", "assistant");
	}

	@Test
	void ca10_5_buscar_historico_num_agente_so_com_lembretes_nao_consulta_nada() {
		long c = conversaCom(CLIENTE, agenteCom(SONNET, "[\"lembretes\"]"));
		// o texto que a busca (se rodasse) acharia: já saiu da janela, que começa depois do corte
		mensagem(c, "user", "segredo antigo");
		mensagem(c, "assistant", "ok");
		jdbc.sql("UPDATE conversa SET janela_desde_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?")
			.params(c, c).update();
		var r = resultadoDaFerramenta(SONNET, "buscar_historico", entrada("termos", "segredo"));
		assertThat(r.get("is_error").asBoolean()).isTrue();
		assertThat(r.get("content").asString()).isEqualTo(naoHabilitada("buscar_historico"));
	}

	@Test
	void ca10_5_criar_lembrete_num_agente_so_com_historico_nao_grava() {
		long c = conversaCom(CLIENTE, agenteCom(SONNET, "[\"historico\"]"));
		var r = resultadoDaFerramenta(SONNET, "criar_lembrete", entrada("quando", futuro(60), "texto", "x"));
		assertThat(r.get("is_error").asBoolean()).isTrue();
		assertThat(r.get("content").asString()).isEqualTo(naoHabilitada("criar_lembrete"));
		assertThat(lembretesPendentes(c)).isEmpty();
	}

	@Test
	void ca10_5_agente_sem_nenhuma_ferramenta_tambem_recusa_listar_lembretes() {
		conversaCom(CLIENTE, agenteCom(SONNET, "[]"));
		var r = resultadoDaFerramenta(SONNET, "listar_lembretes", entrada());
		assertThat(r.get("is_error").asBoolean()).isTrue();
		assertThat(r.get("content").asString()).isEqualTo(naoHabilitada("listar_lembretes"));
	}

	@Test
	void ca10_5_agente_so_com_web_search_nao_executa_lembretes_nem_busca_no_historico() {
		conversaCom(CLIENTE, agenteCom(SONNET, "[\"web_search\"]"));
		claude.roteiro(SONNET,
				Resposta.blocos("tool_use", Resposta.toolUse("a", "criar_lembrete", entrada("quando", futuro(60), "texto", "x")),
						Resposta.toolUse("b", "buscar_historico", entrada("termos", "x")),
						Resposta.toolUse("c", "web_search", entrada("query", "x"))),
				Resposta.texto("ok"));
		falar(CLIENTE, "x");
		var rs = resultados(claude.pedidos().get(1));
		assertThat(rs).hasSize(3);
		for (int i = 0; i < 3; i++) {
			assertThat(rs.get(i).get("is_error").asBoolean()).isTrue();
		}
		assertThat(rs.get(0).get("content").asString()).isEqualTo(naoHabilitada("criar_lembrete"));
		assertThat(rs.get(1).get("content").asString()).isEqualTo(naoHabilitada("buscar_historico"));
		assertThat(rs.get(2).get("content").asString()).isEqualTo(naoHabilitada("web_search"));
		assertThat(contar("lembrete", "")).isZero();
	}

	@Test
	void ca10_5_ferramenta_oferecida_e_desconhecida_no_mesmo_turno_so_a_oferecida_executa() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		claude.roteiro(SONNET,
				Resposta.blocos("tool_use", Resposta.toolUse("a", "apagar_tudo", entrada()),
						Resposta.toolUse("b", "criar_lembrete", entrada("quando", futuro(120), "texto", "pão"))),
				Resposta.texto("ok"));
		falar(CLIENTE, "x");
		var rs = resultados(claude.pedidos().get(1));
		assertThat(rs.get(0).get("is_error").asBoolean()).isTrue();
		assertThat(rs.get(1).get("is_error").asBoolean()).isFalse();
		assertThat(lembretesPendentes(c)).containsExactly("pão");
	}

	// port: test_ferramentas_json_corrompido
	@Test
	void ca10_5_ferramentas_json_corrompido_da_o_error_sem_tools_e_a_resposta_normal() {
		long agente = agenteCom(SONNET, "[]");
		jdbc.sql("UPDATE agente SET ferramentas_json = '{nao json' WHERE id = ?").param(agente).update();
		conversaCom(CLIENTE, agente);
		falar(CLIENTE, "oi");
		assertThat(log.tem("ERROR", "ferramentas_json inválido no agente " + agente)).isTrue();
		assertThat(claude.pedidos().getFirst().json().has("tools")).isFalse();
		assertThat(textosEnviados()).containsExactly("resposta do agente");
	}

	@Test
	void ca10_5_ferramentas_json_que_nao_e_lista_nao_da_erro_e_nao_oferece_nada() {
		long agente = agenteCom(SONNET, "{\"web_search\":1}");
		conversaCom(CLIENTE, agente);
		falar(CLIENTE, "oi");
		assertThat(log.tem("ERROR", "ferramentas_json inválido")).isFalse();
		assertThat(claude.pedidos().getFirst().json().has("tools")).isFalse();
	}

	@Test
	void ca10_5_agente_com_central_nao_recebe_central_e_o_tool_use_central_cai_no_erro() {
		long c = conversaCom(CLIENTE, agenteCom(SONNET, "[\"central\",\"historico\"]"));
		var r = resultadoDaFerramenta(SONNET, "central_lancar", Map.of("valor", 10));
		assertThat(nomesDasTools(claude.pedidos().getFirst())).containsExactly("buscar_historico");
		assertThat(r.get("is_error").asBoolean()).isTrue();
		assertThat(r.get("content").asString()).isEqualTo(naoHabilitada("central_lancar"));
		assertThat(mensagens(c)).hasSize(2);
	}

	@Test
	void ca10_5_so_central_habilitada_nao_manda_tools() {
		conversaCom(CLIENTE, agenteCom(SONNET, "[\"central\"]"));
		falar(CLIENTE, "oi");
		assertThat(claude.pedidos().getFirst().json().has("tools")).isFalse();
	}
}
