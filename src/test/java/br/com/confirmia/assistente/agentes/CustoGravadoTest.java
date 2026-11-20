package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.12 (D9, custos.py:1-93): cada volta do laço grava uma linha em uso com o custo do Python; falha ao gravar nunca derruba
 * a resposta; conversa não autorizada não gera custo; concorrência; o /api/custos soma os três tipos.
 */
@Timeout(120)
class CustoGravadoTest extends BaseDoCerebro {

	private long agente;
	private long conversa;

	@BeforeEach
	void semear() {
		agente = agenteTres(SONNET);
		conversa = conversaCom(CLIENTE, agente);
	}

	private static boolean mesmoDouble(Object gravado, String literalDoPython) {
		return Double.doubleToLongBits(((Number) gravado).doubleValue()) == Double.doubleToLongBits(Double.parseDouble(literalDoPython));
	}

	// port: test_cada_volta_do_laco_grava_uma_linha
	@Test
	void ca10_12_cada_volta_do_laco_grava_uma_linha_com_todos_os_campos() {
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "listar_lembretes", entrada()).comUso(100, 20, 30, 40, 0),
				Resposta.texto("fim").comUso(1000, 2000, 3000, 500, 2));
		falar(CLIENTE, "oi");
		var linhas = usos(conversa);
		assertThat(linhas).hasSize(2);
		var primeira = linhas.get(0);
		assertThat(primeira.get("tipo")).isEqualTo("resposta");
		assertThat(num(primeira.get("conversa_id"))).isEqualTo(conversa);
		assertThat(primeira.get("jid")).isEqualTo(CLIENTE);
		assertThat(num(primeira.get("agente_id"))).isEqualTo(agente);
		assertThat(primeira.get("modelo")).isEqualTo(SONNET);
		assertThat(num(primeira.get("tokens_entrada"))).isEqualTo(100);
		assertThat(num(primeira.get("tokens_cache_lido"))).isEqualTo(20);
		assertThat(num(primeira.get("tokens_cache_gravado"))).isEqualTo(30);
		assertThat(num(primeira.get("tokens_saida"))).isEqualTo(40);
		assertThat(num(primeira.get("buscas_web"))).isZero();
		assertThat(primeira.get("criado_em")).isEqualTo(agoraMais(0));
		var segunda = linhas.get(1);
		assertThat(num(segunda.get("tokens_entrada"))).isEqualTo(1000);
		assertThat(num(segunda.get("tokens_cache_lido"))).isEqualTo(2000);
		assertThat(num(segunda.get("tokens_cache_gravado"))).isEqualTo(3000);
		assertThat(num(segunda.get("tokens_saida"))).isEqualTo(500);
		assertThat(num(segunda.get("buscas_web"))).isEqualTo(2);
		assertThat(mesmoDouble(segunda.get("custo_usd"), "0.0349")).as("" + segunda.get("custo_usd")).isTrue();
	}

	@Test
	void ca10_12_o_criado_em_vem_do_relogio_injetado() {
		sextaDezHoras();
		falar(CLIENTE, "oi");
		assertThat(usos(conversa).getFirst().get("criado_em")).isEqualTo("2026-10-02T10:00:00");
	}

	@Test
	void ca10_12_prefixo_mais_longo_vence_no_modelo_gravado() {
		long a = conversaCom(TERCEIRO, agenteTres("claude-opus-5-5-20260101"));
		claude.roteiro("claude-opus-5-5-20260101", Resposta.texto("ok").comUso(123, 456, 789, 1011, 0));
		falar(TERCEIRO, "oi");
		var linha = usos(a).getFirst();
		assertThat(linha.get("modelo")).isEqualTo("claude-opus-5-5-20260101");
		assertThat(mesmoDouble(linha.get("custo_usd"), "0.0247482")).as("" + linha.get("custo_usd")).isTrue();
	}

	@Test
	void ca10_12_modelo_desconhecido_usa_o_maximo_e_o_aviso_sai_uma_vez_so() {
		String modelo = "modelo-desconhecido-" + System.nanoTime();
		long a = conversaCom(TERCEIRO, agenteTres(modelo));
		claude.roteiro(modelo, Resposta.texto("um").comUso(1000, 2000, 3000, 500, 2), Resposta.texto("dois").comUso(1000, 2000, 3000, 500, 2));
		falar(TERCEIRO, "oi");
		falar(TERCEIRO, "de novo");
		var linhas = usos(a);
		assertThat(linhas).hasSize(2);
		for (var l : linhas) {
			assertThat(mesmoDouble(l.get("custo_usd"), "0.0945")).as("" + l.get("custo_usd")).isTrue();
		}
		assertThat(log.quantos("WARNING", "Modelo '" + modelo + "' sem preço na tabela: custo calculado pelo preço mais caro"))
			.isEqualTo(1);
	}

	// port: test_campos_ruins_no_usage_viram_zero
	// port: test_usage_com_none_no_cache_nao_quebra
	@ParameterizedTest
	@ValueSource(strings = { "null", "true", "1.5", "\"9\"", "-4" })
	void ca10_12_usage_com_valor_ruim_conta_zero_e_a_resposta_segue(String ruim) {
		String corpo = "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"" + SONNET
				+ "\",\"content\":[{\"type\":\"text\",\"text\":\"segue\"}],\"stop_reason\":\"end_turn\",\"usage\":{\"input_tokens\":"
				+ ruim + ",\"cache_read_input_tokens\":" + ruim + ",\"cache_creation_input_tokens\":" + ruim
				+ ",\"output_tokens\":" + ruim + ",\"server_tool_use\":{\"web_search_requests\":" + ruim + "}}}";
		claude.roteiro(SONNET, Resposta.corpoCru(200, corpo));
		falar(CLIENTE, "oi");
		assertThat(textosEnviados()).containsExactly("segue");
		var l = usos(conversa).getFirst();
		assertThat(num(l.get("tokens_entrada")) + num(l.get("tokens_cache_lido")) + num(l.get("tokens_cache_gravado"))
				+ num(l.get("tokens_saida")) + num(l.get("buscas_web"))).isZero();
		assertThat(((Number) l.get("custo_usd")).doubleValue()).isZero();
	}

	@Test
	void ca10_12_usage_sem_o_objeto_ou_sem_campos_conta_zero() {
		var semCampos = new LinkedHashMap<String, Object>();
		claude.roteiro(SONNET, Resposta.texto("a").comUsoCru(semCampos));
		falar(CLIENTE, "oi");
		assertThat(textosEnviados()).containsExactly("a");
		assertThat(usos(conversa)).hasSize(1);
		assertThat(num(usos(conversa).getFirst().get("tokens_saida"))).isZero();
	}

	// port: test_custo_gravado_mesmo_sem_entrega_no_whatsapp
	@Test
	void ca10_12_custo_gravado_mesmo_sem_entrega_no_whatsapp() {
		evo.falhar("sendtext", "500");
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> evo.chamadas("sendtext").size() >= 1, 10);
		assentar();
		assertThat(usos(conversa)).hasSize(1);
		assertThat(mensagens(conversa)).isEmpty();
	}

	// port: test_custo_gravado_quando_claude_nao_devolve_texto
	@Test
	void ca10_12_custo_gravado_quando_o_claude_nao_devolve_texto() {
		claude.roteiro(SONNET, Resposta.texto("   "));
		falar(CLIENTE, "oi");
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(usos(conversa, "resposta")).hasSize(1);
	}

	@Test
	void ca10_12_chamada_que_falhou_nao_grava_uso_e_as_voltas_anteriores_ficam() {
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "listar_lembretes", entrada()), Resposta.erro(400, "invalid_request_error"));
		falar(CLIENTE, "oi");
		assertThat(usos(conversa)).hasSize(1);
	}

	// port: test_falha_ao_gravar_uso_nao_derruba_a_resposta
	@Test
	void ca10_12_falha_ao_gravar_por_inteiro_gigante_da_o_error_e_a_resposta_segue() {
		String corpo = "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"" + SONNET
				+ "\",\"content\":[{\"type\":\"text\",\"text\":\"segue\"}],\"stop_reason\":\"end_turn\","
				+ "\"usage\":{\"input_tokens\":9223372036854775808,\"output_tokens\":1}}";
		claude.roteiro(SONNET, Resposta.corpoCru(200, corpo));
		falar(CLIENTE, "oi");
		assertThat(textosEnviados()).containsExactly("segue");
		assertThat(usos(conversa)).isEmpty();
		assertThat(log.tem("ERROR", "Falha ao registrar o custo da chamada (resposta, " + SONNET + ")")).isTrue();
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
	}

	@Test
	void ca10_12_falha_ao_gravar_por_tabela_trancada_da_o_error_e_a_resposta_segue() {
		jdbc.sql("ALTER TABLE uso RENAME TO uso_trancada").update();
		falar(CLIENTE, "oi");
		assertThat(textosEnviados()).containsExactly("resposta do agente");
		assertThat(log.tem("ERROR", "Falha ao registrar o custo da chamada (resposta, " + SONNET + ")")).isTrue();
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
	}

	// port: test_jid_nao_autorizado_nao_gera_custo
	@Test
	void ca10_12_conversa_nao_autorizada_nao_gera_custo_nem_chama_a_anthropic() {
		long naoAutorizada = conversa(idPrincipal, TERCEIRO, "individual", 0, "AGENTE", agente, 0, null);
		postar(msg(TERCEIRO).texto("oi"));
		aquietar();
		assertThat(claude.pedidos()).isEmpty();
		assertThat(contar("uso", "")).isZero();
		assertThat(usos(naoAutorizada)).isEmpty();
	}

	// port: test_uso_de_um_jid_nao_vai_para_outro
	@Test
	void ca10_12_uso_de_uma_conversa_nao_vai_para_a_outra() {
		long outra = conversaCom(TERCEIRO, agenteTres(SONNET));
		falar(CLIENTE, "oi");
		assertThat(usos(conversa)).hasSize(1);
		assertThat(usos(outra)).isEmpty();
		falar(TERCEIRO, "oi");
		assertThat(usos(outra)).hasSize(1);
		assertThat(usos(outra).getFirst().get("jid")).isEqualTo(TERCEIRO);
	}

	@Test
	void ca10_12_o_jid_do_uso_e_o_recebido_mesmo_se_a_conversa_for_apagada_durante_a_chamada() {
		var retencao = claude.segurar(p -> true);
		postar(msg(CLIENTE).texto("oi"));
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(conversa).update();
		retencao.liberar();
		esperarAte(() -> contar("uso", "") >= 1, 10);
		assentar();
		var l = jdbc.sql("SELECT conversa_id, jid FROM uso").query().listOfRows().getFirst();
		assertThat(num(l.get("conversa_id"))).isEqualTo(conversa);
		assertThat(l.get("jid")).isEqualTo(CLIENTE);
	}

	// port: test_mensagens_simultaneas_gravam_um_uso_cada
	@RepeatedTest(3)
	void ca10_12_dez_mensagens_simultaneas_de_conversas_diferentes_gravam_um_uso_cada() throws Exception {
		var ids = new ArrayList<Long>();
		for (int i = 30; i < 40; i++) {
			ids.add(conversaCom(jidN(i), agenteTres(SONNET)));
		}
		var largada = new CountDownLatch(1);
		var threads = new ArrayList<Thread>();
		for (int i = 30; i < 40; i++) {
			String jid = jidN(i);
			var t = Thread.ofVirtual().unstarted(() -> {
				try {
					largada.await();
				}
				catch (InterruptedException erro) {
					return;
				}
				postar(msg(jid).texto("oi"));
			});
			threads.add(t);
			t.start();
		}
		largada.countDown();
		for (var t : threads) {
			t.join();
		}
		esperarEnvios(10);
		assentar();
		for (long id : ids) {
			assertThat(usos(id, "resposta")).hasSize(1);
		}
		assertThat(contar("uso", "tipo = 'resposta'")).isEqualTo(10);
	}

	@Test
	void ca10_12_o_api_custos_soma_resposta_extracao_e_resumo() throws Exception {
		// 5 trocas disparam a extração (haiku) e o par final o resumo, com 60+ na janela semeada
		for (int i = 0; i < 30; i++) {
			mensagem(conversa, "user", "u" + i);
			mensagem(conversa, "assistant", "a" + i);
		}
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("NADA").comUso(100, 0, 0, 10, 0), Resposta.texto("resumo novo").comUso(200, 0, 0, 20, 0));
		jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) - 8 WHERE id = ?")
			.params(conversa, conversa).update();
		falar(CLIENTE, "oi");
		assertThat(usos(conversa, "resposta")).hasSize(1);
		assertThat(usos(conversa, "extracao")).hasSize(1);
		assertThat(usos(conversa, "resumo")).hasSize(1);
		double soma = jdbc.sql("SELECT total(custo_usd) FROM uso").query(Double.class).single();
		var r = mvc.perform(MockMvcRequestBuilders.get("/api/custos?dias=1").header("Authorization", "Bearer " + tokenDoDono())
			.accept(MediaType.APPLICATION_JSON)).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(200);
		var j = JSON.readTree(r.getResponse().getContentAsString());
		assertThat(j.get("periodo").get("total").asDouble()).isCloseTo(soma, within(1e-12));
	}
}
