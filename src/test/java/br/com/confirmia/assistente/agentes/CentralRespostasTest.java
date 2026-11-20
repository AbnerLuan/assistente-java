package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11a.6 e CA11a.7 (D4, D5): resposta malformada e erros da Central. Escrita com 200 que não é um objeto JSON nunca confirma o
 * lançamento; redirect não é seguido nem vira incerto; 5xx em escrita é incerto; o corpo é lido como o {@code json.loads(bytes)}
 * do Python (BOM, UTF-16/32, byte inválido); e cada tipo de erro 4xx chega ao modelo com o texto de {@code _texto_do_erro}.
 */
@Timeout(300)
class CentralRespostasTest extends BaseDaCentral {

	static final String LANCADO_OK = "{\"descricao\":\"Pão ç\",\"chave\":\"k\"}";

	private static String talvez(String acao) {
		return "pode ter sido " + acao + "; n\u00e3o repita sem conferir: use central_resumo ou pergunte ao usu\u00e1rio.";
	}

	static Stream<Arguments> corposQueNaoSaoObjeto() {
		var l = new ArrayList<Arguments>();
		for (String nome : ESCRITAS) {
			for (String corpo : List.of("<html>ok</html>", "", "null", "[]", "\"texto\"", "{quebrado", "123", "true", "[{\"descricao\":\"x\"}]",
					"{\"descricao\":\"x\"} lixo", "{\"a\":1}{\"b\":2}")) {
				l.add(Arguments.of(nome, corpo));
			}
		}
		return l.stream();
	}

	// port: test_200_sem_json_objeto_em_escrita_nao_confirma_lancamento
	@ParameterizedTest(name = "{0} com corpo [{1}]")
	@MethodSource("corposQueNaoSaoObjeto")
	void ca11a_6_escrita_com_200_sem_objeto_json_nunca_confirma_e_e_incerta(String nome, String corpo) {
		central.roteiro(Resp.bytes(200, "text/html", corpo.getBytes(StandardCharsets.UTF_8)));
		Exception e = falha(nome, args(nome));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).isEqualTo("A Central devolveu uma resposta ileg\u00edvel (HTTP 200): " + talvez("gravado"));
	}

	static Stream<Arguments> leiturasIlegiveis() {
		var l = new ArrayList<Arguments>();
		for (String nome : List.of("central_resumo", "central_catalogo", "central_carteira", "central_compras", "central_metas")) {
			for (String corpo : List.of("<html>ok</html>", "[]", "{quebrado", "", "null", "\"texto\"")) {
				l.add(Arguments.of(nome, corpo));
			}
		}
		return l.stream();
	}

	// port: test_200_sem_json_em_leitura_e_erro
	@ParameterizedTest(name = "{0} com corpo [{1}]")
	@MethodSource("leiturasIlegiveis")
	void ca11a_6_leitura_com_200_sem_objeto_json_e_erro_comum(String nome, String corpo) {
		central.roteiro(Resp.bytes(200, "text/html", corpo.getBytes(StandardCharsets.UTF_8)));
		Exception e = falha(nome, args(nome));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).isEqualTo("A Central devolveu uma resposta ileg\u00edvel (HTTP 200).");
	}

	// port: test_redirecionamento_nao_confirma_lancamento
	@ParameterizedTest
	@ValueSource(ints = { 301, 302, 307 })
	void ca11a_6_redirect_em_escrita_e_leitura_nao_confirma_nao_e_incerto_e_nao_e_seguido(int status) {
		central.roteiro(Resp.vazio(status).com("Location", "https://servico.exemplo.test/"), Resp.vazio(status).com("Location", "/x"));
		String texto = "A Central respondeu com redirecionamento (HTTP " + status + "); nada foi feito. Confira CENTRAL_URL.";
		Exception escrita = falha("central_lancar", args("central_lancar"));
		assertThat(escrita.getMessage()).isEqualTo(texto);
		assertThat(ehIncerto(escrita)).isFalse();
		Exception leitura = falha("central_catalogo", entrada());
		assertThat(leitura.getMessage()).isEqualTo(texto);
		assertThat(central.pedidos()).hasSize(2);
	}

	static Stream<Arguments> cincoXx() {
		return Stream.of(
				Arguments.of(Resp.texto(500, "<html>Whitelabel</html>"), "A Central recusou o pedido (HTTP 500). A Central falhou (HTTP 500): "),
				Arguments.of(Resp.texto(502, "Bad Gateway"), "A Central recusou o pedido (HTTP 502). A Central falhou (HTTP 502): "),
				Arguments.of(Resp.json(503, "[1,2,3]"), "A Central recusou o pedido (HTTP 503). A Central falhou (HTTP 503): "),
				Arguments.of(Resp.json(500, "{\"erro\":\"interno\",\"mensagem\":\"Erro interno\"}"), "Erro interno A Central falhou (HTTP 500): "),
				Arguments.of(Resp.json(500, "{\"mensagem\":{\"a\":1}}"), "A Central recusou o pedido (HTTP 500). A Central falhou (HTTP 500): "),
				Arguments.of(Resp.json(500, "{\"erro\":null,\"mensagem\":null}"), "A Central recusou o pedido (HTTP 500). A Central falhou (HTTP 500): "),
				Arguments.of(Resp.json(500, "{\"mensagem\":\"  Banco fora  \"}"), "Banco fora A Central falhou (HTTP 500): "),
				Arguments.of(Resp.json(599, "{}"), "A Central recusou o pedido (HTTP 599). A Central falhou (HTTP 599): "));
	}

	// port: CA11a.6: 500 com HTML, 502 e 503 com lista em escrita; 500 com mensagem objeto ou nula usa o texto padrao
	@ParameterizedTest
	@MethodSource("cincoXx")
	void ca11a_6_5xx_em_escrita_e_incerto_com_o_texto_do_erro_e_o_pode_ter_sido_gravado(Resp resposta, String prefixo) {
		central.roteiro(resposta);
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).isEqualTo(prefixo + talvez("gravado"));
	}

	@Test
	void ca11a_6_5xx_em_leitura_e_erro_comum_sem_o_pode_ter_sido() {
		central.roteiro(Resp.json(500, "{\"erro\":\"interno\",\"mensagem\":\"Erro interno\"}"), Resp.texto(503, "x"));
		Exception a = falha("central_resumo", entrada());
		assertThat(ehIncerto(a)).isFalse();
		assertThat(a.getMessage()).isEqualTo("Erro interno");
		assertThat(falha("central_compras", entrada()).getMessage()).isEqualTo("A Central recusou o pedido (HTTP 503).");
	}

	@Test
	void ca11a_6_4xx_em_escrita_e_erro_definitivo_nao_incerto() {
		central.roteiro(Resp.texto(403, "<html>Forbidden</html>"), Resp.json(400, "{\"erro\":\"x\",\"mensagem\":\"Ruim.\"}"));
		Exception a = falha("central_lancar", args("central_lancar"));
		assertThat(ehIncerto(a)).isFalse();
		assertThat(a.getMessage()).isEqualTo("A Central recusou o pedido (HTTP 403).");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("Ruim.");
	}

	// --- leitura do corpo como o json.loads(bytes) do Python ---

	static Stream<Arguments> codificacoes() {
		String json = LANCADO_OK;
		return Stream.of(
				Arguments.of("utf-8", utf8Bom(json)),
				Arguments.of("utf-8 sem BOM", json.getBytes(StandardCharsets.UTF_8)),
				Arguments.of("utf-16 LE com BOM", concat(new byte[] { (byte) 0xFF, (byte) 0xFE }, json.getBytes(StandardCharsets.UTF_16LE))),
				Arguments.of("utf-16 BE com BOM", concat(new byte[] { (byte) 0xFE, (byte) 0xFF }, json.getBytes(StandardCharsets.UTF_16BE))),
				Arguments.of("utf-16 LE sem BOM", json.getBytes(StandardCharsets.UTF_16LE)),
				Arguments.of("utf-16 BE sem BOM", json.getBytes(StandardCharsets.UTF_16BE)),
				Arguments.of("utf-32 LE com BOM", concat(new byte[] { (byte) 0xFF, (byte) 0xFE, 0, 0 }, json.getBytes(Charset.forName("UTF-32LE")))),
				Arguments.of("utf-32 BE com BOM", concat(new byte[] { 0, 0, (byte) 0xFE, (byte) 0xFF }, json.getBytes(Charset.forName("UTF-32BE")))),
				Arguments.of("utf-32 LE sem BOM", json.getBytes(Charset.forName("UTF-32LE"))),
				Arguments.of("utf-32 BE sem BOM", json.getBytes(Charset.forName("UTF-32BE"))));
	}

	private static byte[] utf8Bom(String s) {
		return concat(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF }, s.getBytes(StandardCharsets.UTF_8));
	}

	private static byte[] concat(byte[] a, byte[] b) {
		return ByteBuffer.allocate(a.length + b.length).put(a).put(b).array();
	}

	// port: CA11a.6 "Corpo UTF-8 com BOM e lido" + D4.6 (detect_encoding)
	@ParameterizedTest(name = "{0}")
	@MethodSource("codificacoes")
	void ca11a_6_corpo_em_cada_codificacao_do_json_detect_encoding_e_lido(String rotulo, byte[] corpo) throws Exception {
		central.roteiro(Resp.jsonCru(200, corpo));
		assertThat(exec("central_lancar", args("central_lancar")))
			.isEqualTo("Lan\u00e7ado na Central: P\u00e3o \u00e7. Chave (para central_desfazer): k");
	}

	static Stream<byte[]> corposComByteInvalido() {
		return Stream.of(bytes("{\"descricao\":\"", 0xFF, "\",\"chave\":\"k\"}"), bytes("{\"descricao\":\"", 0x80, "\"}"),
				bytes("{\"descricao\":\"", 0xE2, 0x82, "\"}"), bytes("{\"descricao\":\"", 0xC0, 0xAF, "\"}"),
				bytes("{\"descricao\":\"", 0xF8, 0x88, 0x80, 0x80, 0x80, "\"}"));
	}

	private static byte[] bytes(Object... partes) {
		var b = new java.io.ByteArrayOutputStream();
		for (Object p : partes) {
			if (p instanceof String s) {
				b.writeBytes(s.getBytes(StandardCharsets.UTF_8));
			}
			else {
				b.write((Integer) p);
			}
		}
		return b.toByteArray();
	}

	// port: CA11a.6 "byte invalido conta como ilegivel"
	@ParameterizedTest
	@MethodSource("corposComByteInvalido")
	void ca11a_6_byte_invalido_no_corpo_conta_como_ilegivel_em_escrita_e_leitura(byte[] corpo) {
		central.roteiro(Resp.jsonCru(200, corpo), Resp.jsonCru(200, corpo));
		Exception escrita = falha("central_lancar", args("central_lancar"));
		assertThat(ehIncerto(escrita)).isTrue();
		assertThat(escrita.getMessage()).isEqualTo("A Central devolveu uma resposta ileg\u00edvel (HTTP 200): " + talvez("gravado"));
		assertThat(falha("central_resumo", entrada()).getMessage()).isEqualTo("A Central devolveu uma resposta ileg\u00edvel (HTTP 200).");
	}

	@Test
	void ca11a_6_so_o_bom_sem_json_depois_dele_e_ilegivel() {
		central.roteiro(Resp.jsonCru(200, new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF }));
		assertThat(ehIncerto(falha("central_lancar", args("central_lancar")))).isTrue();
	}

	// pelo JsonDoPythonLido: NaN, chave repetida (vale a ultima) e inteiro grande
	@Test
	void ca11a_6_chave_repetida_vale_a_ultima_e_inteiro_enorme_e_nan_sao_aceitos_como_no_python() throws Exception {
		central.roteiro(Resp.json(200, "{\"descricao\":\"a\",\"descricao\":\"b\",\"chave\":\"k\",\"id\":123456789012345678901234567890,\"x\":NaN}"));
		assertThat(exec("central_lancar", args("central_lancar"))).isEqualTo("Lan\u00e7ado na Central: b. Chave (para central_desfazer): k");
	}

	// CA11a.15: "Resposta com campo desconhecido e aceita"
	@Test
	void ca11a_15_resposta_com_campo_desconhecido_e_aceita() throws Exception {
		central.roteiro(Resp.json(200, "{\"descricao\":\"ok\",\"chave\":\"k\",\"campoNovoDaCentral\":{\"a\":[1,2]}}"));
		assertThat(exec("central_lancar", args("central_lancar"))).isEqualTo("Lan\u00e7ado na Central: ok. Chave (para central_desfazer): k");
		central.roteiro(Resp.json(200, "{\"texto\":\"Resumo\",\"versaoNova\":2}"));
		assertThat(exec("central_resumo")).isEqualTo("Resumo");
	}

	// --- CA11a.7: erros da Central (D5) ---

	static Stream<String> errosComSugestoes() {
		return Stream.of("categoria_desconhecida", "conta_desconhecida", "modalidade_desconhecida", "forma_pagamento_desconhecida");
	}

	// port: test_422_com_sugestoes_chega_ao_claude
	@ParameterizedTest
	@MethodSource("errosComSugestoes")
	void ca11a_7_422_com_sugestoes_chega_ao_modelo_so_com_os_textos_e_a_ordem_de_perguntar(String erro) {
		central.roteiro(Resp.json(422, "{\"erro\":\"" + erro + "\",\"mensagem\":\"Nome n\u00e3o encontrado.\",\"sugestoes\":[\"Alimenta\u00e7\u00e3o\",\"Mercado \u2713\",7,null,\"  \",\" Sa\u00fade \"]}"));
		var res = rodarPelaConversa(DONO, mid("SUG"), chamada("central_lancar", args("central_lancar")));
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).isEqualTo("Erro: Nome n\u00e3o encontrado. Sugest\u00f5es da Central: Alimenta\u00e7\u00e3o, Mercado \u2713, Sa\u00fade. Pergunte ao usu\u00e1rio qual usar; n\u00e3o escolha sozinho.");
		assertThat(ultimaResposta()).isEqualTo("pronto");
	}

	// port: test_422_com_sugestoes_de_tipo_errado_nao_quebra, test_ca16_5_422_sem_sugestoes_ou_malformadas
	@ParameterizedTest
	@ValueSource(strings = { "null", "[]", "\"Alimenta\u00e7\u00e3o\"", "{\"a\":1}", "42", "[1,null,\"  \"]", "[{\"a\":1}]" })
	void ca11a_7_sugestoes_que_nao_sao_lista_de_texto_dao_nenhuma(String sugestoes) {
		central.roteiro(Resp.json(422, "{\"erro\":\"categoria_desconhecida\",\"mensagem\":\"Sem categoria.\",\"sugestoes\":" + sugestoes + "}"));
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo(
				"Sem categoria. Sugest\u00f5es da Central: nenhuma. Pergunte ao usu\u00e1rio qual usar; n\u00e3o escolha sozinho.");
	}

	@Test
	void ca11a_7_sem_o_campo_sugestoes_e_sem_mensagem_usa_o_texto_padrao() {
		central.roteiro(Resp.json(422, "{\"erro\":\"conta_desconhecida\"}"));
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo(
				"A Central recusou o pedido (HTTP 422). Sugest\u00f5es da Central: nenhuma. Pergunte ao usu\u00e1rio qual usar; n\u00e3o escolha sozinho.");
	}

	@Test
	void ca11a_7_o_erro_com_sugestoes_vale_sobre_o_401() {
		central.roteiro(Resp.json(401, "{\"erro\":\"categoria_desconhecida\",\"mensagem\":\"m\",\"sugestoes\":[\"a\"]}"));
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).startsWith("m Sugest\u00f5es da Central: a.");
	}

	static Stream<Resp> respostas401() {
		return Stream.of(Resp.json(401, "{\"erro\":\"token_invalido\",\"mensagem\":\"Token inv\u00e1lido\"}"), Resp.vazio(401),
				Resp.json(401, "{\"erro\":\"x\",\"mensagem\":\"m\"}"), Resp.json(400, "{\"erro\":\"token_ausente\"}"),
				Resp.json(403, "{\"erro\":\"token_invalido\"}"), Resp.texto(401, "<html>login</html>"));
	}

	// port: test_ca16_5_401_diz_que_o_token_foi_recusado
	@ParameterizedTest
	@MethodSource("respostas401")
	void ca11a_7_401_ou_token_invalido_diz_que_o_token_foi_recusado_com_e_sem_corpo(Resp resposta) {
		central.roteiro(resposta);
		assertThat(falha("central_lancar", args("central_lancar")).getMessage())
			.isEqualTo("A Central recusou o token do assistente (confira CENTRAL_TOKEN). Nada foi gravado.");
	}

	@Test
	void ca11a_7_429_e_limite_excedido_pedem_para_tentar_depois() {
		central.roteiro(Resp.json(429, "{\"erro\":\"limite_excedido\",\"mensagem\":\"Calma.\"}"), Resp.json(422, "{\"erro\":\"limite_excedido\",\"mensagem\":\"Muito.\"}"),
				Resp.vazio(429));
		String sufixo = " Muitas chamadas seguidas \u00e0 Central: tente de novo daqui a pouco.";
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("Calma." + sufixo);
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("Muito." + sufixo);
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("A Central recusou o pedido (HTTP 429)." + sufixo);
	}

	// port: test_422_dados_invalidos_e_regra_negocio_trazem_detalhe
	@Test
	void ca11a_7_dados_invalidos_com_campo_e_regra_negocio_com_codigo_trazem_o_detalhe_sem_strip() {
		central.roteiro(Resp.json(422, "{\"erro\":\"dados_invalidos\",\"mensagem\":\"Valor inv\u00e1lido.\",\"campo\":\"valor\"}"),
				Resp.json(422, "{\"erro\":\"regra_negocio\",\"mensagem\":\"M\u00eas fechado.\",\"codigo\":\"MES_FECHADO\"}"),
				Resp.json(422, "{\"erro\":\"dados_invalidos\",\"mensagem\":\"x\",\"campo\":\" valor \"}"),
				Resp.json(422, "{\"erro\":\"dados_invalidos\",\"mensagem\":\"y\",\"campo\":\"   \"}"),
				Resp.json(422, "{\"erro\":\"dados_invalidos\",\"mensagem\":\"z\",\"campo\":5}"),
				Resp.json(422, "{\"erro\":\"regra_negocio\",\"mensagem\":\"w\"}"),
				Resp.json(422, "{\"erro\":\"outro\",\"mensagem\":\"v\",\"campo\":\"c\",\"codigo\":\"d\"}"));
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("Valor inv\u00e1lido. (campo: valor)");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("M\u00eas fechado. (c\u00f3digo: MES_FECHADO)");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("x (campo:  valor )");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("y");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("z");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("w");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("v");
	}

	// port: test_404_em_escrita_e_erro
	@Test
	void ca11a_7_404_em_escrita_e_erro_e_nao_o_texto_de_nao_disponivel() {
		central.roteiro(Resp.texto(404, "Not Found"), Resp.vazio(404));
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("A Central recusou o pedido (HTTP 404).");
		assertThat(falha("central_peso", args("central_peso")).getMessage()).isEqualTo("A Central recusou o pedido (HTTP 404).");
	}

	@Test
	void ca11a_7_mensagem_e_trocada_pelo_strip_e_so_texto_conta() {
		central.roteiro(Resp.json(422, "{\"erro\":\"x\",\"mensagem\":\"   \"}"), Resp.json(422, "{\"erro\":\"x\",\"mensagem\":\"\\n m \\t\"}"),
				Resp.json(422, "{\"erro\":\"x\",\"mensagem\":7}"));
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("A Central recusou o pedido (HTTP 422).");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("m");
		assertThat(falha("central_lancar", args("central_lancar")).getMessage()).isEqualTo("A Central recusou o pedido (HTTP 422).");
	}

	@Test
	void ca11a_7_o_erro_chega_ao_modelo_em_toda_ferramenta_com_o_mesmo_texto_de_d5() {
		central.regra(p -> Resp.json(422, Map.of("erro", "regra_negocio", "mensagem", "Nada a fazer.", "codigo", "X1")));
		for (String nome : NOMES) {
			Exception e = falha(nome, args(nome));
			assertThat(e.getMessage()).as(nome).isEqualTo("Nada a fazer. (c\u00f3digo: X1)");
			assertThat(ehIncerto(e)).as(nome).isFalse();
		}
	}
}
