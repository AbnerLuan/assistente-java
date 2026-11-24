package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11a.5 (D4): a Central fora do ar, lenta ou quebrada: o texto exato de cada desfecho em escrita e em leitura, o WARNING só
 * com rótulo e nome da exceção (nunca a mensagem, a URL ou o cabeçalho), e a matriz das 16 ferramentas × cada falha de FALHAS
 * (test_qa_central.py:566-583) pelo laço: tool_result is_error, conteúdo não vazio e o laço termina no texto final. Conexão
 * recusada e nome sem DNS: CentralForaDoArTest e CentralDnsTest; o prazo padrão de 10 s: CentralTimeoutPadraoTest.
 */
@Timeout(600)
class CentralFalhasTest extends BaseDaCentral {

	static final String TALVEZ_GRAVADO = "pode ter sido gravado; não repita sem conferir: use central_resumo ou pergunte ao usuário.";

	private List<String> avisos() {
		return log.linhas().stream().filter(l -> l.startsWith("WARNING Central ")).toList();
	}

	// port: test_timeout_configurado (o prazo de 1 s do profile test) e CA11a.5: timeout de leitura
	@Test
	void ca11a_5_timeout_de_leitura_em_escrita_e_incerto_com_o_texto_do_python() {
		central.roteiro(Resp.silencio());
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).isEqualTo("A Central não respondeu em 1 s: " + TALVEZ_GRAVADO);
		assertThat(avisos()).containsExactly("WARNING Central POST /lancamentos: sem resposta em 1 s");
		assertThat(central.pedidos()).hasSize(1);
	}

	@Test
	void ca11a_5_timeout_de_leitura_em_leitura_e_erro_comum_com_o_texto_do_python() {
		central.roteiro(Resp.silencio());
		Exception e = falha("central_resumo", entrada());
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).isEqualTo("A Central não respondeu em 1 s. Tente de novo daqui a pouco.");
		assertThat(avisos()).containsExactly("WARNING Central GET /resumo: sem resposta em 1 s");
	}

	@Test
	void ca11a_5_o_rotulo_do_log_nunca_leva_valores_nem_query_nem_a_chave_do_desfazer() {
		central.roteiro(Resp.silencio(), Resp.silencio());
		falha("central_lancamentos", entrada("busca", "farmacia-xyz-pessoal"));
		falha("central_desfazer", entrada("chave", "CHAVE-SECRETA-123"));
		assertThat(avisos()).containsExactly("WARNING Central GET /lancamentos: sem resposta em 1 s",
				"WARNING Central DELETE /registros/{chave}: sem resposta em 1 s");
		assertThat(log.tudo()).doesNotContain("farmacia-xyz-pessoal").doesNotContain("CHAVE-SECRETA-123");
		assertThat(logCompleto.tudo()).doesNotContain("farmacia-xyz-pessoal");
	}

	// CA11a.5: conexao fechada depois do pedido
	@Test
	void ca11a_5_conexao_fechada_depois_do_pedido_em_escrita_e_incerta() {
		central.roteiro(Resp.fechar());
		Exception e = falha("central_peso", args("central_peso"));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).isEqualTo("A conexão com a Central caiu no meio do pedido: " + TALVEZ_GRAVADO);
		assertThat(avisos()).containsExactly("WARNING Central POST /peso: falha de conexão (RemoteProtocolError)");
	}

	@Test
	void ca11a_5_conexao_fechada_depois_do_pedido_em_leitura_e_erro_comum() {
		central.roteiro(Resp.fechar());
		Exception e = falha("central_catalogo", entrada());
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).isEqualTo("Não consegui falar com a Central agora. Tente de novo daqui a pouco.");
		assertThat(avisos()).containsExactly("WARNING Central GET /catalogo: falha de conexão (RemoteProtocolError)");
	}

	// CA11a.5: resposta com protocolo invalido
	@Test
	void ca11a_5_resposta_com_protocolo_invalido_e_queda_em_escrita_e_leitura() {
		central.roteiro(Resp.lixo(), Resp.lixo());
		Exception escrita = falha("central_estudo", args("central_estudo"));
		assertThat(ehIncerto(escrita)).isTrue();
		assertThat(escrita.getMessage()).isEqualTo("A conexão com a Central caiu no meio do pedido: " + TALVEZ_GRAVADO);
		Exception leitura = falha("central_metas", args("central_metas"));
		assertThat(ehIncerto(leitura)).isFalse();
		assertThat(leitura.getMessage()).isEqualTo("Não consegui falar com a Central agora. Tente de novo daqui a pouco.");
		assertThat(avisos()).hasSize(2).allMatch(l -> l.contains("falha de conexão (RemoteProtocolError)"));
	}

	@Test
	void ca11a_5_corpo_cortado_no_meio_e_queda_e_nao_resposta_ilegivel() {
		central.roteiro(Resp.corpoCortado());
		Exception e = falha("central_refeicao", args("central_refeicao"));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).startsWith("A conexão com a Central caiu no meio do pedido: ");
		assertThat(avisos()).hasSize(1);
	}

	@Test
	void ca11a_5_central_lenta_mas_dentro_do_prazo_responde_normalmente() throws Exception {
		central.roteiro(Resp.json(200, Map.of("descricao", "devagar", "chave", "k")).aposDormir(400));
		assertThat(exec("central_lancar", args("central_lancar"))).startsWith("Lançado na Central: devagar.");
		assertThat(avisos()).isEmpty();
	}

	@Test
	void ca11a_5_o_aviso_nao_traz_url_porta_cabecalho_nem_mensagem_da_excecao() {
		central.roteiro(Resp.fechar(), Resp.lixo(), Resp.silencio());
		falha("central_lancar", args("central_lancar"));
		falha("central_peso", args("central_peso"));
		falha("central_resumo", entrada());
		String tudo = log.tudo();
		assertThat(tudo).doesNotContain(String.valueOf(central.porta())).doesNotContain("127.0.0.1").doesNotContain("Bearer")
				.doesNotContain("Authorization").doesNotContain("Idempotency");
	}

	// port: test_falha_vira_is_error_sem_derrubar, test_ca16_5_falhas_viram_is_error_sem_vazar_token (FALHAS sem as de conexao recusada e dns, que tem classe propria)
	static Stream<Arguments> matriz() {
		Map<String, Supplier<Resp>> falhas = new java.util.LinkedHashMap<>();
		falhas.put("timeout", Resp::silencio);
		falhas.put("oserror_conexao_fechada", Resp::fechar);
		falhas.put("protocolo", Resp::lixo);
		falhas.put("401_token", () -> Resp.json(401, "{\"erro\":\"token_invalido\",\"mensagem\":\"Token inválido\"}"));
		falhas.put("401_vazio", () -> Resp.vazio(401));
		falhas.put("403", () -> Resp.texto(403, "<html>Forbidden</html>"));
		falhas.put("429", () -> Resp.json(429, "{\"erro\":\"limite_excedido\",\"mensagem\":\"Calma.\"}"));
		falhas.put("500_html", () -> Resp.texto(500, "<html>Whitelabel Error Page</html>"));
		falhas.put("500_json", () -> Resp.json(500, "{\"erro\":\"interno\",\"mensagem\":\"Erro interno\"}"));
		falhas.put("502", () -> Resp.texto(502, "Bad Gateway"));
		falhas.put("503_lista", () -> Resp.json(503, "[1,2,3]"));
		falhas.put("500_mensagem_dict", () -> Resp.json(500, "{\"mensagem\":{\"a\":1}}"));
		falhas.put("500_mensagem_null", () -> Resp.json(500, "{\"erro\":null,\"mensagem\":null}"));
		var l = new java.util.ArrayList<Arguments>();
		for (String nome : NOMES) {
			falhas.forEach((falha, resp) -> l.add(Arguments.of(nome, falha, resp)));
		}
		return l.stream();
	}

	@ParameterizedTest(name = "{0} com {1}")
	@MethodSource("matriz")
	void ca11a_5_cada_ferramenta_com_cada_falha_vira_is_error_e_o_laco_termina_no_texto_final(String nome, String falha,
			Supplier<Resp> resposta) {
		central.roteiro(resposta.get());
		var res = rodarPelaConversa(DONO, mid("FALHA"), chamada(nome, args(nome)));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(textosEnviados()).as("o webhook nao responde Deu problema").doesNotContain(PROBLEMA);
		assertThat(res).hasSize(1);
		assertThat(central.pedidos()).as("a chamada chegou a Central: um pedido, sem retry").hasSize(1);
		assertThat(ehErro(res.getFirst())).as(falha + ": " + conteudo(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).isNotBlank().doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8))
				.doesNotContain("não está habilitada").startsWith("Erro: ");
	}

	// ataque: corpo gigante
	@Test
	void ca11a_5_corpo_gigante_valido_de_leitura_volta_inteiro() throws Exception {
		String grande = "a".repeat(5_000_000);
		central.roteiro(Resp.json(200, "{\"texto\":\"" + grande + "\"}"));
		assertThat(exec("central_resumo")).isEqualTo(grande);
	}

	@Test
	void ca11a_5_corpo_gigante_que_nao_e_json_em_escrita_e_resposta_ilegivel_incerta() {
		central.roteiro(Resp.bytes(200, "text/html", "x".repeat(3_000_000).getBytes(StandardCharsets.UTF_8)));
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).isEqualTo("A Central devolveu uma resposta ilegível (HTTP 200): " + TALVEZ_GRAVADO);
	}

	@Test
	void ca11a_5_json_aninhado_demais_nao_derruba_o_processo_nem_o_laco() {
		central.roteiro(Resp.jsonCru(200, "[".repeat(200_000).getBytes(StandardCharsets.UTF_8)));
		Exception e = falha("central_resumo", entrada());
		assertThat(e.getMessage()).isNotBlank();
		central.roteiro(Resp.jsonCru(200, ("{\"a\":".repeat(100_000)).getBytes(StandardCharsets.UTF_8)));
		falha("central_catalogo", entrada());
		// pelo laco: erro como is_error e a resposta sai
		central.roteiro(Resp.jsonCru(200, "[".repeat(50_000).getBytes(StandardCharsets.UTF_8)));
		var res = rodarPelaConversa(DONO, mid("DEEP"), chamada("central_compras", entrada()));
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(ultimaResposta()).isEqualTo("pronto");
	}

	@Test
	void ca11a_5_central_lenta_em_varias_chamadas_seguidas_nao_acumula_conexoes_nem_trava() throws Exception {
		central.regra(p -> Resp.json(200, Map.of("texto", "ok")).aposDormir(20));
		for (int i = 0; i < 30; i++) {
			assertThat(exec("central_resumo")).isEqualTo("ok");
		}
		assertThat(central.pedidos()).hasSize(30);
	}
}
