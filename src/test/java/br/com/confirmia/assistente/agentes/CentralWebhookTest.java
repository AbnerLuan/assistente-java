package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11a.16 (garantias 4 e 9, D18): o webhook e o laço com a Central. A Central em timeout nunca derruba o webhook ({@code 200
 * {"ok": true}}); o texto final do modelo sai na Evolution falsa, com {@code mensagem_enviada} gravada e o lock solto, sem
 * "Deu problema"; as ferramentas síncronas antigas (lembretes, histórico) seguem no mesmo laço; web_search misturado com central
 * funciona; e o tool_use de uma central_* sem a ferramenta habilitada não executa.
 */
@Timeout(300)
class CentralWebhookTest extends BaseDaCentral {

	// port: test_falha_da_central_nao_derruba_o_webhook, test_ca16_5_falha_nao_derruba_o_webhook
	@Test
	void ca11a_16_central_em_timeout_o_webhook_responde_200_ok_e_o_texto_final_sai_sob_o_lock_com_mensagem_enviada() {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		central.roteiro(Resp.silencio());
		claude.roteiro(SONNET, Resposta.ferramenta("a", "central_lancar", args("central_lancar")),
				Resposta.texto("A Central não respondeu, tenta depois."));
		int antes = envios().size();
		// o postar do teste ja confere 200 {"ok": true}
		var r = postar(msg(DONO, mid("W1")).texto("gastei 10"));
		assertThat(status(r)).isEqualTo(200);
		esperarEnvios(antes + 1);
		assentar();
		assertThat(ultimaResposta()).isEqualTo("A Central não respondeu, tenta depois.");
		assertThat(textosEnviados()).noneMatch(t -> t.contains("Deu problema"));
		assertThat(enviadasRegistradas(idPrincipal)).hasSize(1);
		assertThat(locks.quantos()).isZero();
		var tool = resultadosDaUltimaVolta().getFirst();
		assertThat(ehErro(tool)).isTrue();
		assertThat(conteudo(tool)).startsWith("Erro: A Central não respondeu em 1 s: pode ter sido gravado;");
	}

	@Test
	void ca11a_16_central_em_timeout_numa_consulta_tambem_nao_derruba_o_webhook() {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		central.roteiro(Resp.silencio());
		claude.roteiro(SONNET, Resposta.ferramenta("a", "central_fluxo_mes", entrada("competencia", "2026-10")),
				Resposta.texto("A Central não respondeu."));
		falarMsg(msg(DONO, mid("W16")).texto("o que falta pagar?"));
		assertThat(ultimaResposta()).isEqualTo("A Central não respondeu.");
		assertThat(central.pedidos()).as("a consulta chegou a Central e estourou o prazo").hasSize(1);
		assertThat(conteudo(resultadosDaUltimaVolta().getFirst())).isEqualTo("Erro: A Central não respondeu em 1 s. Tente de novo daqui a pouco.");
		assertThat(textosEnviados()).noneMatch(t -> t.contains("Deu problema"));
	}

	// port: test_ca16_5_sucesso_pelo_webhook
	@Test
	void ca11a_16_sucesso_pelo_webhook_manda_so_a_consulta_e_responde_o_texto_do_modelo() {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		claude.roteiro(SONNET, Resposta.ferramenta("a", "central_compras", entrada()), Resposta.texto("Falta a geladeira."));
		falarMsg(msg(DONO, mid("W16B")).texto("o que falta comprar?"));
		assertThat(ultimaResposta()).isEqualTo("Falta a geladeira.");
		assertThat(central.pedidos().stream().map(p -> p.caminho()).toList()).containsExactly(PREFIXO + "/compras");
		assertThat(locks.quantos()).isZero();
	}

	// port: test_ferramentas_sincronas_antigas_no_mesmo_loop
	@Test
	void ca11a_16_ferramentas_sincronas_antigas_continuam_no_mesmo_laco() {
		long agente = agenteCom(SONNET, "[\"lembretes\",\"historico\",\"central\"]");
		long c = conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		mensagem(c, "user", "falei de abacate ontem");
		String m = mid("SYNC");
		claude.roteiro(SONNET, Resposta.ferramenta("t0", "criar_lembrete", entrada("quando", "2099-01-01T10:00", "texto", "pagar conta")),
				Resposta.ferramenta("t1", "central_lancar", args("central_lancar")), Resposta.ferramenta("t2", "listar_lembretes", entrada()),
				Resposta.ferramenta("t3", "buscar_historico", entrada("termos", "abacate")), Resposta.texto("pronto"));
		falarMsg(msg(DONO, m).texto("oi"));
		var res = resultadosDaUltimaVolta();
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(res.stream().map(r -> ehErro(r)).toList()).containsExactly(false, false, false, false);
		assertThat(conteudo(res.get(0))).startsWith("Lembrete 1 criado");
		assertThat(conteudo(res.get(1))).startsWith("Lançado na Central");
		assertThat(conteudo(res.get(2))).contains("pagar conta");
		assertThat(res.stream().allMatch(r -> r.get("content").isString())).isTrue();
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1");
	}

	// port: test_ferramentas_sincronas_com_erro_continuam_is_error
	@Test
	void ca11a_16_ferramentas_sincronas_com_erro_continuam_is_error_e_a_central_segue() {
		long agente = agenteCom(SONNET, "[\"lembretes\",\"central\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		String m = mid("SYNC2");
		claude.roteiro(SONNET, Resposta.ferramenta("t0", "cancelar_lembrete", entrada("id", 999)),
				Resposta.ferramenta("t1", "criar_lembrete", entrada("quando", "ontem", "texto", "x")),
				Resposta.ferramenta("t2", "cancelar_lembrete", entrada("id", "abc")),
				Resposta.ferramenta("t3", "central_lancar", args("central_lancar")), Resposta.texto("pronto"));
		falarMsg(msg(DONO, m).texto("oi"));
		var res = resultadosDaUltimaVolta();
		assertThat(res.stream().map(r -> ehErro(r)).toList()).containsExactly(true, true, true, false);
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1");
	}

	// port: test_filtro_agente_editado_no_meio_nao_quebra_o_loop
	@Test
	void ca11a_16_agente_editado_no_meio_do_laco_nao_quebra_e_a_resposta_sai() {
		long agente = agenteCentral();
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		var primeira = new java.util.concurrent.atomic.AtomicBoolean();
		claude.regra(p -> {
			if (primeira.compareAndSet(false, true)) {
				jdbc.sql("UPDATE agente SET ferramentas_json = '[]' WHERE id = ?").param(agente).update();
				return Resposta.ferramenta("tu_x", "central_resumo", entrada());
			}
			return Resposta.texto("ok");
		});
		falarMsg(msg(DONO, mid("ED")).texto("x"));
		assertThat(ultimaResposta()).isEqualTo("ok");
		assertThat(central.pedidos()).as("o executor roda: so a oferta foi decidida no comeco").hasSize(1);
	}

	// port: test_ferramenta_inexistente_continua_is_error
	@Test
	void ca11a_16_ferramenta_inexistente_continua_is_error() {
		long agente = agenteCom(SONNET, "[\"lembretes\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, Resposta.ferramenta("t0", "nao_existe", entrada()), Resposta.texto("pronto"));
		falarMsg(msg(DONO, mid("INEX")).texto("oi"));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(resultadosDaUltimaVolta().getFirst())).isTrue();
	}

	// port: test_lembrete_de_outro_jid_continua_isolado
	@Test
	void ca11a_16_lembrete_de_outra_conversa_continua_isolado_com_a_central_no_agente() {
		long outra = conversa(idPrincipal, OUTRO, "individual", 1, null, null, 0, null);
		long doOutro = semearLembrete(outra, "do outro", futuro(600).replace('T', 'T') + ":00");
		long agente = agenteCom(SONNET, "[\"lembretes\",\"central\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, Resposta.ferramenta("t0", "cancelar_lembrete", entrada("id", doOutro)),
				Resposta.ferramenta("t1", "listar_lembretes", entrada()), Resposta.texto("pronto"));
		falarMsg(msg(DONO, mid("ISOL")).texto("oi"));
		var res = resultadosDaUltimaVolta();
		assertThat(ehErro(res.get(0))).isTrue();
		assertThat(conteudo(res.get(1))).doesNotContain("do outro");
		assertThat(lembretesPendentes(outra)).containsExactly("do outro");
	}

	// port: test_filtro_server_tool_use_misturado_com_central
	@Test
	void ca11a_16_web_search_do_servidor_misturado_com_a_central_so_executa_a_central() {
		long agente = agenteCom(SONNET, "[\"web_search\",\"central\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		String m = mid("WS1");
		Map<String, Object> servidor = Map.of("type", "server_tool_use", "id", "srv_1", "name", "web_search", "input", Map.of("query", "x"));
		Map<String, Object> resultadoDaBusca = Map.of("type", "web_search_tool_result", "tool_use_id", "srv_1", "content", List.of());
		claude.roteiro(SONNET, Resposta.blocos("pause_turn", servidor),
				Resposta.blocos("tool_use", servidor, resultadoDaBusca, Resposta.bloco("text", "text", "vou lançar"),
						Resposta.toolUse("tu_c", "central_lancar", args("central_lancar"))),
				Resposta.texto("lançado"));
		falarMsg(msg(DONO, m).texto("gastei"));
		assertThat(ultimaResposta()).isEqualTo("lançado");
		var res = resultadosDaUltimaVolta();
		assertThat(res).hasSize(1);
		assertThat(res.getFirst().get("tool_use_id").asString()).isEqualTo("tu_c");
		assertThat(ehErro(res.getFirst())).isFalse();
		assertThat(central.chavesDasEscritas()).containsExactly(m + ":1");
		assertThat(oferecidas()).contains("web_search", "central_lancar");
	}

	// port: test_filtro_tool_use_chamado_web_search_nao_quebra
	@Test
	void ca11a_16_tool_use_de_cliente_chamado_web_search_nao_tem_executor_e_nao_quebra() {
		long agente = agenteCom(SONNET, "[\"web_search\",\"central\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, Resposta.ferramenta("t0", "web_search", entrada("query", "x")), Resposta.texto("pronto"));
		falarMsg(msg(DONO, mid("WS2")).texto("oi"));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(resultadosDaUltimaVolta().getFirst())).isTrue();
		semPedidos();
	}

	@Test
	void ca11a_16_varias_mensagens_seguidas_do_dono_cada_uma_com_o_seu_turno_e_a_sua_numeracao() {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		var ids = new java.util.ArrayList<String>();
		for (int i = 0; i < 3; i++) {
			String id = mid("SEQ");
			ids.add(id);
			claude.roteiro(SONNET, Resposta.ferramenta("a", "central_lancar", args("central_lancar")),
					Resposta.ferramenta("b", "central_peso", args("central_peso")), Resposta.texto("ok" + i));
			falarMsg(msg(DONO, id).texto("m" + i));
		}
		var esperado = new java.util.ArrayList<String>();
		ids.forEach(i -> {
			esperado.add(i + ":1");
			esperado.add(i + ":2");
		});
		assertThat(central.chavesDasEscritas()).containsExactlyElementsOf(esperado);
	}
}
