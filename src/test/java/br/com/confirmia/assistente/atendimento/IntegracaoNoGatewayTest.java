package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/** CA13.28, CA13.31 e CA13.32 no transporte gateway: a situação sem segredo e o teste do painel contra o {@link GatewayFalso}. */
@Timeout(240)
class IntegracaoNoGatewayTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private JsonNode testarEEsperar() {
		var r = testar(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	// --- CA13.28 situação ---

	// port: test_spec28_gateway.py::test_ca28_20_situacao_no_gateway / test_spec28b_bearer.py::test_ca28b_7_situacao_com_a_url_fixa
	@Test
	void ca13_28_a_situacao_do_gateway_na_ordem_das_chaves_do_python_com_versao_2_na_posicao_de_comum() {
		String cru = texto(lerSituacao(tokenDoDono()));
		String base = gwFalso.url();
		assertThat(cru).startsWith("{\"provedor\":\"empresa\",\"configurado\":true,\"timeout_s\":300,\"concorrencia\":100,\"versao_contrato\":2,"
				+ "\"modo_integracao\":\"gateway\",\"url\":\"" + base + "/integracao\",\"auth_url\":\"" + base + "/auth\",\"cabecalho_auth\":null,"
				+ "\"auth_definida\":null,\"client_id_definido\":true,\"client_secret_definido\":true,\"chave_definida\":true,\"url_retorno\":\""
				+ GatewayFalso.URL_PUBLICA + "/gateway/retorno\",\"token_valido_ate\":null,\"retornos_descartados\":[],\"erros\":[]}");
	}

	@Test
	void ca13_28_nenhum_segredo_aparece_nem_depois_de_um_login_e_de_um_retorno_descartado() throws Exception {
		tokenDoGateway.obterToken();
		retorno(GatewayFalso.corpoDoRetorno("pedido-que-nao-existe"));
		String cru = texto(lerSituacao(tokenDoDono()));
		for (String segredo : List.of(GatewayFalso.CLIENT_ID, GatewayFalso.CLIENT_SECRET, GatewayFalso.CHAVE_B64, GatewayFalso.RETORNO_TOKEN,
				GatewayFalso.PREFIXO_BEARER)) {
			assertThat(cru).as(segredo).doesNotContain(segredo);
		}
		JsonNode s = corpo(lerSituacao(tokenDoDono()));
		assertThat(s.get("token_valido_ate").asString()).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d");
		assertThat(s.get("retornos_descartados").size()).isEqualTo(1);
		assertThat(s.get("url_retorno").asString()).doesNotContain("Bearer").doesNotContain("token");
	}

	@Test
	void ca13_28_os_erros_sao_so_do_transporte_gateway_com_gateway_status_e_sem_dado_do_cliente() {
		semearErro(0, "g-1", "empresa", "gateway", "falha_ia", 200, 12, "FALHA_IA", "2026-10-01T10:00:00", "2026-10-01T10:00:01");
		semearErro(0, "s-1", "empresa", "sincrono", "http_5xx", 503, 12, null, "2026-10-01T10:01:00", "2026-10-01T10:01:01");
		semearErro(0, "g-2", "empresa", "gateway", "timeout " + GatewayFalso.CLIENT_SECRET, null, 30, null, "2026-10-01T10:02:00", null);
		JsonNode erros = corpo(lerSituacao(tokenDoDono())).get("erros");
		assertThat(erros.size()).isEqualTo(2);
		assertThat(erros.get(0).propertyNames()).containsExactly("em", "pedido_id", "modo", "http_status", "duracao_ms", "erro", "gateway_status");
		assertThat(erros.get(0).get("pedido_id").asString()).isEqualTo("g-2");
		assertThat(erros.get(0).get("erro").asString()).startsWith("timeout [credencial]").doesNotContain(GatewayFalso.CLIENT_SECRET)
			.doesNotContain("csec");
		assertThat(erros.get(1).get("gateway_status").asString()).isEqualTo("FALHA_IA");
	}

	// --- CA13.31 testar ---

	// port: test_spec28_gateway.py::test_ca28_21_testar_com_retorno
	@Test
	void ca13_31_com_enviada_ia_e_retorno_no_prazo_o_retorno_e_recebido_com_status_e_acao() throws Exception {
		var futuro = CompletableFuture.supplyAsync(() -> testarEEsperar(), c -> Thread.ofVirtual().start(c));
		String id = esperarIntegracoes(1);
		esperarRecibo(id);
		enviarRetorno(id, Map.of("status", "CONCLUIDO", "acao", "nao_responder"));
		JsonNode r = futuro.get();
		assertThat(r.get("ok").asBoolean()).isTrue();
		assertThat(r.propertyNames()).containsExactly("ok", "duracao_ms", "etapas");
		JsonNode etapas = r.get("etapas");
		assertThat(etapas.get("autenticacao").get("ok").asBoolean()).isTrue();
		assertThat(etapas.get("envio").propertyNames()).containsExactly("ok", "http_status", "status", "mensagem_id", "erro");
		assertThat(etapas.get("envio").get("status").asString()).isEqualTo("ENVIADA_IA");
		assertThat(etapas.get("retorno").get("situacao").asString()).isEqualTo("recebido");
		assertThat(etapas.get("retorno").get("status").asString()).isEqualTo("CONCLUIDO");
		assertThat(etapas.get("retorno").get("acao").asString()).isEqualTo("nao_responder");
	}

	@Test
	void ca13_31_o_envelope_de_teste_vai_cifrado_com_os_ids_de_teste_em_sombra() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		testarEEsperar();
		Map<String, Object> e = gwFalso.envelopes().getFirst();
		assertThat(e.get("versao")).isEqualTo(2);
		assertThat(e.get("acao")).isEqualTo("RECEBER_MENSAGEM_WHATSAPP");
		assertThat(e.get("modo")).isEqualTo("sombra");
		assertThat(e.get("conversaId")).isEqualTo("teste-painel");
		assertThat(e.get("numeroRemetente")).isEqualTo("5500000000000");
		assertThat(e.get("numeroColaborador")).isEqualTo("5500000000001");
		assertThat(e.get("mensagem")).isEqualTo(PedidoDeTeste.TEXTO_DE_TESTE);
		assertThat(e.get("novasAPartirDe")).isEqualTo("m-teste");
	}

	// port: test_spec28_gateway.py::test_ca28_21_testar_sem_retorno_no_prazo
	@Test
	void ca13_31_sem_retorno_no_prazo_da_nao_chegou_sem_erro_e_ok_segue_as_duas_etapas() {
		JsonNode r = testarEEsperar();
		assertThat(r.get("ok").asBoolean()).isTrue();
		assertThat(r.get("etapas").get("retorno").get("situacao").asString()).isEqualTo("nao_chegou");
		assertThat(r.get("etapas").get("retorno").get("status").isNull()).isTrue();
		assertThat(r.get("etapas").get("envio").get("erro").isNull()).isTrue();
	}

	// port: test_spec28_gateway.py::test_ca28_21_testar_recibo_nao_associado
	@Test
	void ca13_31_nao_associado_da_nao_aplicavel() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		JsonNode r = testarEEsperar();
		assertThat(r.get("ok").asBoolean()).isTrue();
		assertThat(r.get("etapas").get("envio").get("status").asString()).isEqualTo("NAO_ASSOCIADO");
		assertThat(r.get("etapas").get("retorno").get("situacao").asString()).isEqualTo("nao_aplicavel");
	}

	// port: test_spec28_gateway.py::test_ca28_21_testar_login_recusado
	@Test
	void ca13_31_login_recusado_da_o_erro_do_login_e_o_envio_nao_e_tentado() {
		gwFalso.statusAuth = 401;
		JsonNode r = testarEEsperar();
		assertThat(r.get("ok").asBoolean()).isFalse();
		assertThat(r.get("etapas").get("autenticacao").get("erro").asString())
			.isEqualTo("o login no gateway foi recusado (HTTP 401): confira o client id e o client secret no servidor");
		assertThat(r.get("etapas").get("envio").get("ok").asBoolean()).isFalse();
		assertThat(r.get("etapas").get("envio").get("erro").isNull()).isTrue();
		assertThat(gwFalso.integracoes()).isEmpty();
	}

	// port: test_spec28_gateway.py::test_ca28_21_testar_401_no_envio_nao_renova
	@Test
	void ca13_31_o_401_no_envio_da_o_erro_do_envio_sem_novo_login() {
		gwFalso.proximoStatus(401);
		JsonNode r = testarEEsperar();
		assertThat(r.get("ok").asBoolean()).isFalse();
		assertThat(r.get("etapas").get("autenticacao").get("ok").asBoolean()).isTrue();
		assertThat(r.get("etapas").get("envio").get("http_status").asInt()).isEqualTo(401);
		assertThat(r.get("etapas").get("envio").get("erro").asString()).isEqualTo("o gateway respondeu HTTP 401: recusou o pedido");
		assertThat(gwFalso.logins.get()).as("sem novo login").isEqualTo(1);
		assertThat(gwFalso.integracoes()).as("um POST só: o 401 não repete").hasSize(1);
	}

	@Test
	void ca13_31_o_503_e_a_falha_de_conexao_seguem_o_explicar() {
		gwFalso.proximoStatus(503);
		assertThat(testarEEsperar().get("etapas").get("envio").get("erro").asString()).isEqualTo("o gateway respondeu HTTP 503: erro no servidor da empresa");
		controle.zerar();
		gwFalso.parar();
		JsonNode r = testarEEsperar();
		assertThat(r.get("ok").asBoolean()).isFalse();
		assertThat(r.get("etapas").get("autenticacao").get("erro").asString()).startsWith("não foi possível conectar ao gateway para o login");
	}

	@Test
	void ca13_31_o_login_demorado_estoura_o_prazo_do_teste_com_o_texto_do_gateway() {
		gwFalso.atrasoAuthMs = 6000;
		JsonNode r = testarEEsperar();
		assertThat(r.get("etapas").get("autenticacao").get("erro").asString()).isIn("o gateway não respondeu em 3 segundos",
				"o login no gateway não respondeu em 1 segundos");
	}

	@Test
	void ca13_31_o_login_e_proprio_o_cache_nao_muda_nada_vai_a_atendimento_pedido_e_o_bearer_do_teste_nao_sai() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		assertThat(tokenDoGateway.tokenValidoAte()).isNull();
		gwFalso.proxima((t, e) -> t.responder(200, gwFalso.recibo(e, "NAO_ASSOCIADO", Map.of("mensagemId", "id-" + GatewayFalso.PREFIXO_BEARER + "1-fim"))));
		var r = testar(tokenDoDono());
		assertThat(texto(r)).doesNotContain(GatewayFalso.PREFIXO_BEARER + "1");
		assertThat(corpo(r).get("etapas").get("envio").get("mensagem_id").asString()).startsWith("id-").endsWith("-fim").contains("[credencial]")
			.doesNotContain(GatewayFalso.PREFIXO_BEARER);
		assertThat(tokenDoGateway.tokenValidoAte()).as("o token em cache segue vazio").isNull();
		assertThat(pedidosGravados()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(gwFalso.logins.get()).isEqualTo(1);
		assertThat(log.tem("INFO", "teste do painel")).isTrue();
		assertThat(log.tudo()).doesNotContain(GatewayFalso.PREFIXO_BEARER);
	}

	// --- CA13.32 ---

	// port: test_spec28_gateway.py::test_ca28_21_testar_429
	@Test
	void ca13_32_dez_testes_juntos_de_usuarios_diferentes_so_um_passa_no_gateway() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		List<Callable<Integer>> tarefas = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			String token = comFuncao("editor-" + i, "editar");
			tarefas.add(() -> status(testar(token)));
		}
		var codigos = emParalelo(tarefas);
		assertThat(codigos.stream().filter(c -> c == 200)).hasSize(1);
		assertThat(codigos.stream().filter(c -> c == 429)).hasSize(9);
		assertThat(gwFalso.logins.get()).isEqualTo(1);
	}

	@Test
	void ca13_32_o_segundo_em_menos_de_10_s_da_429_e_depois_libera() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		gwFalso.statusAuth = 500;
		assertThat(status(testar(tokenDoDono()))).isEqualTo(200);
		MvcResult r = testar(tokenDoDono());
		assertThat(status(r)).isEqualTo(429);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("Aguarde o teste anterior terminar");
		relogio.monotonico().avancar(Duration.ofSeconds(11));
		assertThat(status(testar(tokenDoDono()))).isEqualTo(200);
	}
}
