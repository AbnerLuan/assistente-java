package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * CA13.15 e CA13.16: o callback {@code POST /gateway/retorno} (retorno.py), pelo MockMvc. Sem o token certo, 401 {@code {"ok": false}}; com
 * ele, SEMPRE 200 {@code {"ok": true}}, mesmo quando descarta (código na fila e no WARNING). O corpo cru de 2 MiB, os cabeçalhos
 * repetidos e os bytes não-ASCII estão em CallbackHttpRealTest (o MockMvc não os reproduz).
 */
@Timeout(180)
class CallbackDoGatewayTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private static final String TOKEN = GatewayFalso.RETORNO_TOKEN;
	private static final String OUTRO_TOKEN = "rtOUTRAINSTALACAO_Zz9Yy8Xx7Ww6Vv5Uu4Tt3Ss2Rr1Qq0Pp";

	private MvcResult postar(String authorization, String corpo) throws Exception {
		var req = MockMvcRequestBuilders.post("/gateway/retorno").contentType(MediaType.APPLICATION_JSON).content(corpo);
		if (authorization != null) {
			req.header("Authorization", authorization);
		}
		return mvc.perform(req).andReturn();
	}

	private void ok(MvcResult r) throws Exception {
		assertThat(r.getResponse().getStatus()).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"ok\":true}");
	}

	private List<Object> codigos() {
		return esperas.descartes().stream().map(d -> d.get("codigo")).toList();
	}

	static Stream<Arguments> naoAutenticados() {
		return Stream.of(Arguments.of("sem cabecalho", (String) null), Arguments.of("outro esquema", "Basic " + TOKEN), Arguments.of("token vazio", "Bearer "),
				Arguments.of("so o esquema", "Bearer"), Arguments.of("token errado", "Bearer " + TOKEN + "x"), Arguments.of("token de outra instalacao", "Bearer " + OUTRO_TOKEN),
				Arguments.of("caixa trocada", "Bearer " + TOKEN.toUpperCase()), Arguments.of("caixa trocada 2", "Bearer " + TOKEN.toLowerCase()),
				Arguments.of("token com espaco no fim", "Bearer " + TOKEN + " "), Arguments.of("token curto", "Bearer " + TOKEN.substring(0, 10)),
				Arguments.of("so o token", TOKEN), Arguments.of("nao ascii", "Bearer " + TOKEN.replace("K", "Ķ")), Arguments.of("dois tokens", "Bearer " + TOKEN + " " + TOKEN),
				Arguments.of("esquema com tab", "Bearer\t" + TOKEN), Arguments.of("token entre aspas", "Bearer \"" + TOKEN + "\""));
	}

	// port: test_spec28b_bearer.py::test_ca28b_3_cabecalho_ruim_401_sem_ler_o_corpo, test_spec28_gateway.py::test_ca28_7_27_token_errado_401_e_de_outra_instalacao_401, test_qa_spec28_ataques.py::test_ca28_7_27_variacoes_do_cabecalho_nao_passam
	@ParameterizedTest(name = "ca13_15_{0}")
	@MethodSource("naoAutenticados")
	void ca13_15_sem_o_token_certo_401_ok_false_e_nada_entra_nos_descartes(String nome, String authorization) throws Exception {
		var r = postar(authorization, GatewayFalso.corpoDoRetorno("qualquer-id"));
		assertThat(r.getResponse().getStatus()).isEqualTo(401);
		assertThat(texto(r)).isEqualTo("{\"ok\":false}");
		assertThat(esperas.descartes()).isEmpty();
		assertThat(texto(r)).doesNotContain(TOKEN);
		assertThat(r.getResponse().getHeaderNames().stream().map(n -> r.getResponse().getHeader(n))).noneMatch(v -> v != null && v.contains(TOKEN));
		assertThat(log.tudo()).doesNotContain(TOKEN);
	}

	// port: test_spec28b_bearer.py::test_ca28b_3_dois_cabecalhos_authorization_401, test_qa_spec28_ataques.py::test_ca28_7_27_dois_cabecalhos_authorization_401
	@Test
	void ca13_15_dois_cabecalhos_authorization_dao_401_mesmo_com_o_certo_num_deles() throws Exception {
		var r = mvc.perform(MockMvcRequestBuilders.post("/gateway/retorno").contentType(MediaType.APPLICATION_JSON).content("{}")
			.header("Authorization", "Bearer " + TOKEN, "Bearer " + TOKEN)).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(401);
		var r2 = mvc.perform(MockMvcRequestBuilders.post("/gateway/retorno").contentType(MediaType.APPLICATION_JSON).content("{}")
			.header("Authorization", "Bearer errado", "Bearer " + TOKEN)).andReturn();
		assertThat(r2.getResponse().getStatus()).isEqualTo(401);
		assertThat(esperas.descartes()).isEmpty();
	}

	// port: test_spec28b_bearer.py::test_ca28b_3_sessao_do_painel_nao_substitui_o_token, test_qa_spec28_ataques.py::test_ca28_7_sessao_do_painel_nao_substitui_o_token
	@Test
	void ca13_15_a_sessao_do_painel_bearer_jwt_nao_substitui_o_token() throws Exception {
		criarUsuario("admin-gw", Map.of("logs", "ver"));
		String jwt = assinar(CABECALHO, payload("1", "1", expiraEm(java.time.Duration.ofHours(1))), SEGREDO);
		var r = postar("Bearer " + jwt, GatewayFalso.corpoDoRetorno("x"));
		assertThat(r.getResponse().getStatus()).isEqualTo(401);
		assertThat(texto(r)).isEqualTo("{\"ok\":false}");
	}

	// port: test_spec28b_bearer.py::test_ca28b_3_token_na_query_nao_vale
	@Test
	void ca13_15_o_token_na_query_nao_vale() throws Exception {
		for (String q : List.of("?token=" + TOKEN, "?authorization=Bearer%20" + TOKEN, "?access_token=" + TOKEN)) {
			var r = mvc.perform(MockMvcRequestBuilders.post("/gateway/retorno" + q).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
			assertThat(r.getResponse().getStatus()).as(q).isEqualTo(401);
			assertThat(texto(r)).doesNotContain(TOKEN);
		}
	}

	// port: test_spec28b_bearer.py::test_ca28b_2_esquema_sem_diferenciar_maiusculas, test_ca28b_2_o_token_diferencia_maiusculas
	@ParameterizedTest(name = "ca13_15_esquema {0}")
	@ValueSource(strings = { "bearer", "BEARER", "Bearer", "bEaReR" })
	void ca13_15_o_esquema_vale_em_qualquer_caixa(String esquema) throws Exception {
		ok(postar(esquema + " " + TOKEN, GatewayFalso.corpoDoRetorno("desconhecido-1")));
		assertThat(codigos()).containsExactly("pedido_desconhecido");
	}

	// port: test_spec28b_bearer.py::test_ca28b_1_bearer_certo_entrega_o_retorno_e_envia
	@Test
	void ca13_15_o_bearer_certo_entrega_o_retorno_a_tarefa_e_grava_o_info_de_aceito() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno(id)));
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
		assertThat(log.tem("INFO", "Gateway da empresa: retorno do pedido " + id + " aceito")).isTrue();
		assertThat(esperas.descartes()).isEmpty();
	}

	// --- CA13.16 ---

	private String cifrado(Map<String, Object> dados) {
		return Oraculo13a.JSON.writeValueAsString(Map.of("payload", CifraDeTeste.cifrar(dados, GatewayFalso.CHAVE)));
	}

	// port: test_spec28_gateway.py::test_ca28_7_8_todos_os_descartes_respondem_200, test_spec28b_bearer.py::test_ca28b_6_descartes_e_excecao_respondem_200, test_qa_spec28_ataques.py::test_ca28_7_malformados_respondem_200_e_o_pedido_segue_esperando
	@ParameterizedTest(name = "ca13_16_descarte {0}")
	@MethodSource("descartes")
	void ca13_16_cada_descarte_responde_200_entra_na_fila_e_grava_o_warning(String codigo, String corpo, String idNoLog) throws Exception {
		ok(postar("Bearer " + TOKEN, corpo));
		assertThat(codigos()).containsExactly(codigo);
		assertThat(esperas.descartes().getFirst().get("id_pedido")).isEqualTo("-".equals(idNoLog) ? null : idNoLog);
		assertThat(log.tem("WARNING", "Gateway da empresa: retorno descartado (" + codigo + "), pedido " + idNoLog)).isTrue();
		assertThat(log.tudo()).doesNotContain(TOKEN);
	}

	static Stream<Arguments> descartes() {
		return Stream.of(
				Arguments.of("json_invalido", "isto nao e json", "-"),
				Arguments.of("json_invalido", "", "-"),
				Arguments.of("json_invalido", "[1,2]", "-"),
				Arguments.of("json_invalido", "null", "-"),
				Arguments.of("json_invalido", "{\"payload\":123}", "-"),
				Arguments.of("json_invalido", "{\"payload\":null}", "-"),
				Arguments.of("json_invalido", "{\"outro\":\"x\"}", "-"),
				Arguments.of("json_invalido", "{\"payload\":\"AAAA\",\"payload\":5}", "-"),
				Arguments.of("cifra_invalida", "{\"payload\":\"AAAA\"}", "-"),
				Arguments.of("cifra_invalida", "{\"payload\":\"@@@\"}", "-"),
				Arguments.of("cifra_invalida", "{\"payload\":\"" + CifraDeTeste.cifrar(Map.of("a", 1), new byte[32]) + "\"}", "-"),
				Arguments.of("corpo_grande", "{\"payload\":\"" + "A".repeat(256 * 1024) + "\"}", "-"));
	}

	@Test
	void ca13_16_sem_id_pedido_em_texto_vira_sem_id_pedido() throws Exception {
		for (Object ruim : new Object[] { null, 123, "", List.of("x"), true }) {
			var dados = GatewayFalso.dadosDoRetorno("x", Map.of());
			if (ruim == null) {
				dados.remove("idPedido");
			}
			else {
				dados.put("idPedido", ruim);
			}
			ok(postar("Bearer " + TOKEN, cifrado(dados)));
		}
		assertThat(codigos()).hasSize(5).containsOnly("sem_id_pedido");
		assertThat(esperas.descartes()).allMatch(d -> d.get("id_pedido") == null);
		assertThat(log.quantos("WARNING", "retorno descartado (sem_id_pedido), pedido -")).isEqualTo(5);
	}

	// port: test_qa_spec28_ataques.py::test_ca28_25_id_pedido_ilegivel_nao_vai_ao_log_nem_a_fila
	@Test
	void ca13_16_o_id_pedido_so_vai_ao_log_e_a_fila_quando_casa_a_forma_de_id() throws Exception {
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno("id-legivel-123")));
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno("id ilegivel com espaco \nSEGREDO-NO-ID")));
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno("a".repeat(65))));
		assertThat(esperas.descartes()).extracting(d -> d.get("id_pedido")).containsExactly(null, null, "id-legivel-123");
		assertThat(log.tudo()).doesNotContain("SEGREDO-NO-ID").doesNotContain("a".repeat(65));
		assertThat(log.tem("WARNING", "retorno descartado (pedido_desconhecido), pedido id-legivel-123")).isTrue();
		assertThat(log.tem("WARNING", "retorno descartado (pedido_desconhecido), pedido -")).isTrue();
	}

	// port: test_qa_spec28_ataques.py::test_ca28_7_content_type_errado_e_corpo_no_limite
	@ParameterizedTest(name = "ca13_16_content_type {0}")
	@ValueSource(strings = { "text/plain", "application/octet-stream", "application/x-www-form-urlencoded", "text/html; charset=latin1", "application/json; charset=utf-16" })
	void ca13_16_qualquer_content_type_e_lido(String tipo) throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		var r = mvc.perform(MockMvcRequestBuilders.post("/gateway/retorno").header("Authorization", "Bearer " + TOKEN).header("Content-Type", tipo)
			.content(GatewayFalso.corpoDoRetorno(id).getBytes(StandardCharsets.UTF_8))).andReturn();
		ok(r);
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
	}

	// port: test_qa_spec28_ataques.py::test_ca28_7_content_type_errado_e_corpo_no_limite (256 KiB exatos passam)
	@Test
	void ca13_16_corpo_de_256_kib_exatos_e_lido_e_um_byte_a_mais_da_corpo_grande() throws Exception {
		String base = "{\"payload\":\"x\"}";
		String exato = base + " ".repeat(256 * 1024 - base.length());
		ok(postar("Bearer " + TOKEN, exato));
		assertThat(codigos()).containsExactly("cifra_invalida");
		ok(postar("Bearer " + TOKEN, exato + " "));
		assertThat(codigos()).containsExactly("corpo_grande", "cifra_invalida");
	}

	// port: test_spec28_gateway.py::test_ca28_7_8_todos_os_descartes_respondem_200 (repetido, mensagem_id_diferente, destino_divergente pelo callback)
	@Test
	void ca13_16_pedido_repetido_e_destino_divergente_tambem_respondem_200_com_o_codigo_do_resolver() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno(id, Map.of("numeroRemetente", "5500000000000"))));
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno(id, Map.of("mensagemId", "outro"))));
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno(id)));
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
		assertThat(codigos()).containsExactly("mensagem_id_diferente", "destino_divergente");
	}

	// port: test_qa_spec28_ataques.py::test_ca28_7_malformados_respondem_200_e_o_pedido_segue_esperando
	@Test
	void ca13_16_o_malformado_nao_derruba_o_pedido_que_segue_esperando() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		ok(postar("Bearer " + TOKEN, "lixo"));
		ok(postar("Bearer " + TOKEN, "{\"payload\":\"AAAA\"}"));
		assertThat(f.isDone()).isFalse();
		ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno(id)));
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
	}

	// port: test_qa_spec28_ataques.py::test_descartes_guardam_so_os_20_mais_novos
	@Test
	void ca13_16_a_fila_guarda_os_20_mais_novos_o_mais_novo_primeiro() throws Exception {
		for (int i = 0; i < 25; i++) {
			ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno("ped-" + i)));
		}
		assertThat(esperas.descartes()).hasSize(20);
		assertThat(esperas.descartes().getFirst().get("id_pedido")).isEqualTo("ped-24");
		assertThat(esperas.descartes().getLast().get("id_pedido")).isEqualTo("ped-5");
	}

	// port: test_spec28_gateway.py::test_ca28_18_access_log_mascara_o_token_do_callback, test_spec28b_bearer.py::test_ca28b_8_callback_nao_deixa_o_token_em_nenhum_log
	@Test
	void ca13_21_o_token_do_callback_nao_aparece_em_nenhum_log() throws Exception {
		postar("Bearer " + TOKEN, "lixo");
		postar("Bearer " + TOKEN + "x", "lixo");
		postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno("x"));
		assertThat(log.tudo()).doesNotContain(TOKEN).doesNotContain(GatewayFalso.CHAVE_B64);
	}

	// port: test_spec28_gateway.py::test_ca28_7_27_token_errado_401_e_de_outra_instalacao_401 (resposta sem o token)
	@Test
	void ca13_15_a_resposta_nunca_traz_o_token_nem_o_corpo_recebido() throws Exception {
		var r = postar("Bearer " + TOKEN, "{\"segredo\":\"valor-do-corpo\"}");
		assertThat(texto(r)).isEqualTo("{\"ok\":true}").doesNotContain(TOKEN).doesNotContain("valor-do-corpo");
	}

	@Test
	void ca13_16_a_resposta_sai_sem_io_de_rede_nem_whatsapp_com_a_evolution_travada_o_200_chega_em_menos_de_1_s() throws Exception {
		var travada = new java.util.concurrent.CountDownLatch(1);
		evo.antesDeResponderSendText((pedido, id) -> {
			try {
				travada.await(20, java.util.concurrent.TimeUnit.SECONDS);
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
			}
		});
		try {
			var pedido = PedidosDaEmpresa.pedidoV1();
			String id = (String) pedido.get("pedido_id");
			var f = chamarEmSegundoPlano(pedido, 77L);
			esperarRecibo(id);
			long inicio = System.nanoTime();
			ok(postar("Bearer " + TOKEN, GatewayFalso.corpoDoRetorno(id)));
			ok(postar("Bearer " + TOKEN, "lixo"));
			assertThat(java.time.Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(java.time.Duration.ofSeconds(1));
			assertThat(esperarResultado(f).acao()).isEqualTo("responder");
			assertThat(evo.chamadas("sendText")).isEmpty();
		}
		finally {
			travada.countDown();
		}
	}
}
