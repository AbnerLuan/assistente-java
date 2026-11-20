package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/** CA10.3 (limite de 5 chamadas) e CA10.4 (tool_use, pause_turn, blocos crus, texto final) do laço (agentes.py:471-536). */
@Timeout(120)
class LacoDoAgenteTest extends BaseDoCerebro {

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
	}

	private Resposta listar(int i) {
		return Resposta.ferramenta("t" + i, "listar_lembretes", entrada());
	}

	// port: test_ferramenta_em_loop_infinito
	@Test
	void ca10_3_dez_tool_use_seguidos_param_em_5_pedidos_com_erro_e_nada_gravado() {
		var dez = new ArrayList<Resposta>();
		for (int i = 0; i < 10; i++) {
			dez.add(listar(i));
		}
		claude.roteiro(SONNET, dez.toArray(new Resposta[0]));
		falar(CLIENTE, "x");
		assertThat(claude.pedidos()).hasSize(5);
		assertThat(usos(conversa, "resposta")).hasSize(5);
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).isTrue();
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
	}

	@Test
	void ca10_3_quatro_tool_use_e_um_texto_respondem_o_texto_em_5_pedidos() {
		claude.roteiro(SONNET, listar(1), listar(2), listar(3), listar(4), Resposta.texto("pronto"));
		falar(CLIENTE, "x");
		assertThat(claude.pedidos()).hasSize(5);
		assertThat(textosEnviados()).containsExactly("pronto");
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
		assertThat(usos(conversa, "resposta")).hasSize(5);
	}

	@Test
	void ca10_3_cinco_tool_use_e_o_texto_na_sexta_nunca_e_pedido() {
		claude.roteiro(SONNET, listar(1), listar(2), listar(3), listar(4), listar(5), Resposta.texto("tarde demais"));
		falar(CLIENTE, "x");
		assertThat(claude.pedidos()).hasSize(5);
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
	}

	@Test
	void ca10_3_quinta_resposta_ainda_em_tool_use_mas_com_texto_envia_o_texto() {
		claude.roteiro(SONNET, listar(1), listar(2), listar(3), listar(4),
				Resposta.blocos("tool_use", Resposta.bloco("text", "text", "parcial útil"),
						Resposta.toolUse("t5", "listar_lembretes", entrada())));
		falar(CLIENTE, "x");
		assertThat(claude.pedidos()).hasSize(5);
		assertThat(textosEnviados()).containsExactly("parcial útil");
	}

	@Test
	void ca10_3_o_log_de_cada_volta_leva_modelo_e_contagens_sem_o_texto() {
		claude.roteiro(SONNET, Resposta.texto("segredo-da-resposta").comUso(11, 22, 33, 44, 0));
		falar(CLIENTE, "pergunta-privada-7731");
		assertThat(log.tem("INFO", "Claude (" + SONNET + "): entrada=11 cache_lido=22 cache_gravado=33 saída=44")).isTrue();
		assertThat(log.tudo()).doesNotContain("pergunta-privada-7731").doesNotContain("segredo-da-resposta");
	}

	@Test
	void ca10_4_tool_use_ecoa_os_blocos_crus_e_manda_um_tool_result_por_bloco_na_ordem() {
		var desconhecido = new LinkedHashMap<String, Object>();
		desconhecido.put("type", "bloco_do_futuro");
		desconhecido.put("extra", Map.of("a", List.of(1, 2, 3), "b", "ç"));
		desconhecido.put("nulo", null);
		var bloco1 = Resposta.toolUse("toolu_A", "listar_lembretes", entrada());
		var bloco2 = Resposta.toolUse("toolu_B", "cancelar_lembrete", entrada("id", 99999));
		var texto = Resposta.bloco("text", "text", "vou ver");
		claude.roteiro(SONNET, Resposta.blocos("tool_use", texto, desconhecido, bloco1, bloco2), Resposta.texto("fim"));
		falar(CLIENTE, "x");
		var pedidos = claude.pedidos();
		assertThat(pedidos).hasSize(2);
		var m = mensagensDe(pedidos.get(1));
		assertThat(m).hasSize(3);
		var assistant = m.get(1);
		assertThat(assistant.get("role").asString()).isEqualTo("assistant");
		assertThat(assistant.get("content").toString()).isEqualTo(AnthropicFalsa.compacto(List.of(texto, desconhecido, bloco1, bloco2)));
		var user = m.get(2);
		assertThat(user.get("role").asString()).isEqualTo("user");
		var rs = user.get("content");
		assertThat(rs).hasSize(2);
		assertThat(rs.get(0).get("type").asString()).isEqualTo("tool_result");
		assertThat(rs.get(0).get("tool_use_id").asString()).isEqualTo("toolu_A");
		assertThat(rs.get(0).get("content").asString()).isEqualTo("Nenhum lembrete pendente.");
		assertThat(rs.get(0).get("is_error").asBoolean()).isFalse();
		assertThat(rs.get(1).get("tool_use_id").asString()).isEqualTo("toolu_B");
		assertThat(rs.get(1).get("is_error").asBoolean()).isTrue();
		assertThat(rs.get(1).get("content").asString()).isEqualTo("Erro: Não existe lembrete pendente com id 99999.");
		assertThat(textosEnviados()).containsExactly("fim");
	}

	@Test
	void ca10_4_a_segunda_chamada_leva_o_mesmo_system_modelo_e_ferramentas_da_primeira() {
		claude.roteiro(SONNET, listar(1), Resposta.texto("fim"));
		falar(CLIENTE, "x");
		var p = claude.pedidos();
		var a = p.get(0).json();
		var b = p.get(1).json();
		for (String campo : List.of("model", "max_tokens", "system", "cache_control", "tools", "output_config")) {
			assertThat(b.get(campo)).as(campo).isEqualTo(a.get(campo));
		}
	}

	// port: test_pause_turn_continua
	@Test
	void ca10_4_pause_turn_reenvia_so_o_assistant_e_a_resposta_e_o_texto_da_ultima() {
		var parcial = Resposta.bloco("text", "text", "parcial ");
		claude.roteiro(SONNET, Resposta.blocos("pause_turn", parcial), Resposta.texto("final"));
		falar(CLIENTE, "busca algo");
		var pedidos = claude.pedidos();
		assertThat(pedidos).hasSize(2);
		var m = mensagensDe(pedidos.get(1));
		assertThat(m).hasSize(2);
		assertThat(m.get(1).get("role").asString()).isEqualTo("assistant");
		assertThat(m.get(1).get("content").toString()).isEqualTo(AnthropicFalsa.compacto(List.of(parcial)));
		assertThat(textosEnviados()).containsExactly("final");
		assertThat(usos(conversa, "resposta")).hasSize(2);
	}

	@Test
	void ca10_4_pause_turn_com_blocos_de_busca_do_servidor_voltam_identicos() {
		var uso = Resposta.bloco("server_tool_use", "id", "srvtoolu_1");
		uso.put("name", "web_search");
		uso.put("input", Map.of("query", "cotação do dólar"));
		var resultado = Resposta.bloco("web_search_tool_result", "tool_use_id", "srvtoolu_1");
		resultado.put("content", List.of(Map.of("type", "web_search_result", "url", "https://exemplo.invalid/a", "title", "t",
				"encrypted_content", "EqgfCioIAhgB==")));
		claude.roteiro(SONNET, Resposta.blocos("pause_turn", uso, resultado), Resposta.texto("R$ 5"));
		falar(CLIENTE, "dólar?");
		var assistant = mensagensDe(claude.pedidos().get(1)).get(1);
		assertThat(assistant.get("content").toString()).isEqualTo(AnthropicFalsa.compacto(List.of(uso, resultado)));
		assertThat(textosEnviados()).containsExactly("R$ 5");
	}

	@Test
	void ca10_4_pause_turn_sem_fim_tambem_para_em_5_pedidos() {
		for (int i = 0; i < 8; i++) {
			claude.roteiro(SONNET, Resposta.blocos("pause_turn", Resposta.bloco("text", "text", "...")));
		}
		falar(CLIENTE, "x");
		assertThat(claude.pedidos()).hasSize(5);
		assertThat(textosEnviados()).containsExactly("...");
	}

	@Test
	void ca10_4_blocos_text_multiplos_sao_juntados_sem_separador_e_com_strip() {
		claude.roteiro(SONNET, Resposta.blocos("end_turn", Resposta.bloco("text", "text", "  olá "),
				Resposta.bloco("thinking", "thinking", "ignorado"), Resposta.bloco("text", "text", "mundo\n  ")));
		falar(CLIENTE, "x");
		assertThat(textosEnviados()).containsExactly("olá mundo");
	}

	@Test
	void ca10_4_so_a_ultima_resposta_conta_para_o_texto_final() {
		claude.roteiro(SONNET,
				Resposta.blocos("tool_use", Resposta.bloco("text", "text", "texto da 1ª"),
						Resposta.toolUse("t1", "listar_lembretes", entrada())),
				Resposta.texto("só esta"));
		falar(CLIENTE, "x");
		assertThat(textosEnviados()).containsExactly("só esta");
	}

	// port: test_claude_resposta_vazia
	@ParameterizedTest
	@ValueSource(strings = { "   ", "", "\n\t ", "  " })
	void ca10_4_texto_vazio_ou_so_espacos_da_a_resposta_de_erro_e_nada_gravado(String vazio) {
		claude.roteiro(SONNET, Resposta.texto(vazio));
		falar(CLIENTE, "x");
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).isTrue();
		assertThat(usos(conversa, "resposta")).hasSize(1);
	}

	@Test
	void ca10_4_resposta_sem_nenhum_bloco_text_da_erro() {
		claude.roteiro(SONNET, Resposta.blocos("end_turn"), Resposta.blocos("refusal"));
		falar(CLIENTE, "x");
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(claude.pedidos()).hasSize(1);
	}

	@Test
	void ca10_4_stop_reason_diferente_de_tool_use_e_pause_turn_para_e_envia_o_texto() {
		claude.roteiro(SONNET, Resposta.texto("cortado", "max_tokens"));
		falar(CLIENTE, "x");
		assertThat(claude.pedidos()).hasSize(1);
		assertThat(textosEnviados()).containsExactly("cortado");
	}

	@Test
	void ca10_4_resposta_sem_stop_reason_para_o_laco() {
		claude.roteiro(SONNET, new Resposta(200, null, List.of(Map.of("type", "text", "text", "sem stop")),
				Resposta.uso(1, 0, 0, 1, 0), Map.of(), ServidorLoopback.Modo.NORMAL, null));
		falar(CLIENTE, "x");
		assertThat(textosEnviados()).containsExactly("sem stop");
	}

	@Test
	void ca10_4_texto_enorme_e_enviado_inteiro_e_gravado() {
		String enorme = "á".repeat(60_000);
		claude.roteiro(SONNET, Resposta.texto(enorme));
		falar(CLIENTE, "x");
		assertThat(textosEnviados()).containsExactly(enorme);
		assertThat(mensagens(conversa).get(1).get("conteudo")).isEqualTo(enorme);
	}

	@Test
	void ca10_4_tool_use_de_ferramenta_com_entrada_nao_objeto_vira_erro_de_ferramenta_e_o_laco_segue() {
		// "input" nulo e lista: o Python faz **bloco.input e cai no except: tool_result de erro, laço segue
		var b = new LinkedHashMap<String, Object>();
		b.put("type", "tool_use");
		b.put("id", "t1");
		b.put("name", "listar_lembretes");
		b.put("input", List.of(1));
		claude.roteiro(SONNET, Resposta.blocos("tool_use", b), Resposta.texto("seguiu"));
		falar(CLIENTE, "x");
		var r = resultados(claude.pedidos().get(1)).get(0);
		assertThat(r.get("is_error").asBoolean()).isTrue();
		assertThat(r.get("content").asString()).startsWith("Erro: ");
		assertThat(textosEnviados()).containsExactly("seguiu");
	}
}
