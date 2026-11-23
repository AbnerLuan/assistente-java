package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;
import tools.jackson.databind.JsonNode;

/**
 * CA17.9 (o laço da assistente, D4, at.py:658-686) e os portes de CA42.4/CA42.8 que passam pelo laço. O laço é o da assistente, não
 * o do cérebro: corpo só com model/max_tokens/system/tools/messages, até 9 chamadas (8 rodadas e uma última que só pode fechar a
 * resposta), eco do assistant reconstruído só com text e tool_use, pause_turn é fim.
 */
class LacoDaAssistenteTest extends BaseDaAssistente {

	private static Map<String, Object> vazio() {
		return Map.of();
	}

	// port: test_spec42_assistente.py::test_ca42_4_o_modelo_pede_as_sete_ferramentas_e_cada_uma_devolve_os_dados_da_fixture
	@Test
	void ca17_9_uma_resposta_com_sete_tool_use_executa_as_sete_na_ordem() throws IOException {
		var c = cenario();
		roteiro(varias(pede("buscar_logs", mapa("nivel", "ERROR")), pede("estado_numeros", vazio()), pede("situacao_integracao", vazio()),
				pede("pedidos_recentes", mapa("so_erros", true)), pede("config_numero", mapa("numero_id", numA)),
				pede("mensagens_conversa", mapa("conversa_id", c.conversa())), pede("ler_documento", mapa("nome", "manual-tecnico"))));
		var r = perguntarOk("faz tudo");
		assertThat(chamadas()).hasSize(2);
		assertThat(campo(r.path("fontes"), "ferramenta")).containsExactlyElementsOf(TODAS_AS_FERRAMENTAS);
		var segunda = chamada(1);
		var rs = resultados(segunda);
		assertThat(rs).hasSize(7);
		assertThat(campo(JSON.valueToTree(rs), "tool_use_id")).containsExactly("tu_0", "tu_1", "tu_2", "tu_3", "tu_4", "tu_5", "tu_6");
		assertThat(rs).noneMatch(b -> b.has("is_error"));
		var msgs = segunda.path("messages");
		assertThat(msgs).hasSize(3);
		assertThat(msgs.get(1).path("role").asString()).isEqualTo("assistant");
		assertThat(msgs.get(2).path("role").asString()).isEqualTo("user");
		var logs = saida(segunda, 0);
		assertThat(campo(logs.path("registros"), "mensagem")).containsExactly("timeout no endpoint", "gateway respondeu 502");
		assertThat(logs.path("registros").get(1).path("traceback").asString()).isEqualTo("Traceback: boom na linha 7");
		assertThat(campo(saida(segunda, 1).path("numeros"), "apelido")).contains("João - Vendas", "Maria - Suporte");
		var integ = saida(segunda, 2);
		assertThat(integ.has("erros")).isTrue();
		assertThat(campo(saida(segunda, 3).path("pedidos"), "pedido_id")).containsExactly("ped-0001");
		assertThat(saida(segunda, 3).path("pedidos").get(0).path("gateway_status").asString()).isEqualTo("ENVIADA_IA");
		assertThat(saida(segunda, 3).path("pedidos").get(0).path("http_status").asInt()).isEqualTo(502);
		assertThat(saida(segunda, 4).path("numero_id").asLong()).isEqualTo(numA);
		assertThat(campo(saida(segunda, 5).path("mensagens"), "autor")).containsExactly("cliente", "ia");
		assertThat(saida(segunda, 5).path("mensagens").get(0).path("texto").asString()).isEqualTo(BOLETO);
		assertThat(saida(segunda, 6).path("conteudo").asString()).isEqualTo(lerDocumento("manual-tecnico"));
	}

	// port: test_spec42_assistente.py::test_ca42_8_para_depois_de_8_rodadas_de_ferramenta
	@Test
	void ca17_9_30_respostas_tool_use_dao_9_chamadas_8_fontes_e_a_resposta_de_falha() {
		PonteDaAssistente.repetir(30, PonteDaAssistente.ferramenta("estado_numeros", vazio(), "t"));
		var r = perguntarOk("oi");
		assertThat(r.path("fontes")).hasSize(8);
		assertThat(chamadas()).hasSize(9);
		assertThat(r.path("resposta").asString()).isEqualTo("Não consegui terminar a análise: passei de 8 rodadas de consulta sem fechar a resposta."
				+ "\n\nFontes: " + String.join("; ", java.util.Collections.nCopies(8, "estado_numeros")));
		assertThat(linhas().stream().map(m -> m.get("papel"))).containsExactly("user", "assistant");
		assertThat(linhas().get(1).get("texto")).isEqualTo(r.path("resposta").asString());
		assertThat(JSON.readTree((String) linhas().get(1).get("fontes_json"))).isEqualTo(r.path("fontes"));
	}

	// port: test_spec42_assistente.py::test_ca42_8_oito_rodadas_e_o_texto_na_nona_chamada_ainda_responde
	@Test
	void ca17_9_oito_tool_use_e_um_texto_na_nona_chamada_ainda_responde() {
		PonteDaAssistente.repetir(8, PonteDaAssistente.ferramenta("estado_numeros", vazio(), "t"));
		roteiro(resposta("Fechei.\n\nFontes: n"));
		var r = perguntarOk("oi");
		assertThat(r.path("fontes")).hasSize(8);
		assertThat(r.path("resposta").asString()).isEqualTo("Fechei.\n\nFontes: n");
		assertThat(chamadas()).hasSize(9);
	}

	// port: test_spec42_assistente.py::test_ca42_8_resposta_cortada_por_max_tokens_e_vazia_sao_legiveis
	@Test
	void ca17_9_max_tokens_acrescenta_o_aviso_e_content_vazio_vira_sem_resposta() {
		roteiro(PonteDaAssistente.texto("Metade da resp", "max_tokens"), PonteDaAssistente.blocos("end_turn"));
		assertThat(perguntarOk("a").path("resposta").asString()).isEqualTo("Metade da resp\n\n(A resposta foi cortada pelo limite de tamanho.)");
		assertThat(perguntarOk("b").path("resposta").asString()).isEqualTo("(sem resposta)");
	}

	// port: test_spec42_assistente.py::test_resposta_so_com_blocos_desconhecidos_nao_quebra
	@Test
	void ca17_9_content_null_so_thinking_tool_use_so_com_texto_e_pause_turn() {
		roteiro(PonteDaAssistente.blocos("end_turn", PonteDaAssistente.bloco("thinking", "thinking", "x")),
				PonteDaAssistente.blocos("tool_use", PonteDaAssistente.bloco("text", "text", "sem tool_use")),
				PonteDaAssistente.conteudoNulo("end_turn").comUsoCru(null),
				PonteDaAssistente.blocos("pause_turn", PonteDaAssistente.bloco("text", "text", "pausou")));
		assertThat(perguntarOk("a").path("resposta").asString()).isEqualTo("(sem resposta)");
		assertThat(perguntarOk("b").path("resposta").asString()).isEqualTo("sem tool_use");
		assertThat(perguntarOk("c").path("resposta").asString()).isEqualTo("(sem resposta)");
		var d = perguntarOk("d");
		assertThat(d.path("resposta").asString()).isEqualTo("pausou");
		assertThat(chamadas()).as("uma chamada por pergunta: pause_turn é fim, não eco").hasSize(4);
	}

	@Test
	void ca17_9_o_eco_do_assistant_so_tem_text_e_tool_use_e_input_falsy_vira_objeto_vazio() {
		var thinking = PonteDaAssistente.bloco("thinking", "thinking", "pensando");
		var texto = PonteDaAssistente.bloco("text", "text", "vou olhar");
		var uso = new LinkedHashMap<String, Object>();
		uso.put("type", "tool_use");
		uso.put("id", "tu_9");
		uso.put("name", "estado_numeros");
		uso.put("input", null);
		var outro = PonteDaAssistente.bloco("redacted_thinking", "data", "abc");
		roteiro(PonteDaAssistente.blocos("tool_use", thinking, texto, uso, outro));
		perguntarOk("oi");
		JsonNode eco = chamada(1).path("messages").get(1);
		assertThat(eco.path("role").asString()).isEqualTo("assistant");
		assertThat(eco.path("content")).hasSize(2);
		assertThat(eco.path("content").get(0)).isEqualTo(JSON.readTree("{\"type\":\"text\",\"text\":\"vou olhar\"}"));
		assertThat(eco.path("content").get(1)).isEqualTo(JSON.readTree("{\"type\":\"tool_use\",\"id\":\"tu_9\",\"name\":\"estado_numeros\",\"input\":{}}"));
		assertThat(eco.toString()).doesNotContain("thinking");
	}

	// port: test_spec42_assistente.py::test_tool_use_com_input_ausente_ou_estranho_vira_erro_para_o_modelo
	@Test
	void ca17_9_tool_use_com_input_ausente_ou_estranho_vira_erro_para_o_modelo() {
		roteiro(varias(pede("buscar_logs", null), pede("buscar_logs", "texto"), pede("buscar_logs", mapa("limite", mapa("$gt", 1))),
				pede("buscar_logs", mapa("1", 2))));
		perguntarOk("oi");
		var rs = resultados(chamada(1));
		assertThat(rs).hasSize(4);
		assertThat(rs).allMatch(BaseDaAssistente::ehErro);
	}

	// port: test_spec42_assistente.py::test_ca42_4_o_laco_entrega_o_erro_ao_modelo_como_tool_result_is_error
	@Test
	void ca17_9_o_laco_entrega_o_erro_como_tool_result_is_error_true_so_nos_que_falharam() {
		roteiro(varias(pede("buscar_logs", mapa("desde", "2020-01-01")), pede("mensagens_conversa", mapa("conversa_id", 424242)),
				pede("ler_documento", mapa("nome", "../../.env")), pede("inventada", vazio()), pede("config_numero", null),
				pede("estado_numeros", vazio())));
		var r = perguntarOk("oi");
		assertThat(chamadas()).hasSize(2);
		var rs = resultados(chamada(1));
		assertThat(rs).hasSize(6);
		assertThat(rs.subList(0, 5)).allMatch(b -> b.path("is_error").asBoolean(false));
		assertThat(rs.get(5).has("is_error")).as("a chave não aparece nos que deram certo").isFalse();
		assertThat(rs.subList(0, 5)).allMatch(b -> desembrulhar(b.path("content").asString()).has("erro"));
		assertThat(r.path("resposta").asString()).startsWith("Pronto.");
	}

	// port: test_spec42_assistente.py::test_ca42_8_constantes_do_laco_e_chamada_a_api
	@Test
	void ca17_9_as_constantes_do_laco() {
		assertThat(LacoDaAssistente.MAX_RODADAS).isEqualTo(8);
		assertThat(LacoDaAssistente.MAX_TOKENS).isEqualTo(2048);
		assertThat(LacoDaAssistente.MENSAGENS_DE_CONTEXTO).isEqualTo(10);
		assertThat(LacoDaAssistente.PRAZO_TOTAL_PADRAO.toSeconds()).isEqualTo(90);
		assertThat(AssistenteTecnica.LIMITE_POR_HORA).isEqualTo(30);
		assertThat(AssistenteTecnica.LIMITE_POR_DIA).isEqualTo(300);
		assertThat(AssistenteTecnica.RETENCAO_DIAS).isEqualTo(90);
		assertThat(List.of(FerramentasDaAssistente.LIMITE_LOGS, FerramentasDaAssistente.LIMITE_PEDIDOS, FerramentasDaAssistente.LIMITE_MENSAGENS,
				FerramentasDaAssistente.DIAS_MAXIMOS_DO_PERIODO)).containsExactly(100, 50, 50, 7);
	}
}
