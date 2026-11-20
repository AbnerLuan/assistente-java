package br.com.confirmia.assistente.servicos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.nucleo.FaixasInternas;
import br.com.confirmia.assistente.nucleo.PythonTexto;
import br.com.confirmia.assistente.painel.BaseDePainel;
import tools.jackson.databind.JsonNode;

/**
 * CA05.12 (D6): os dois testes de serviço ({@code POST /api/servicos/{id}/testar} com o serviço salvo e
 * {@code POST /api/servicos/testar} com a configuração do formulário, sem salvar) contra um servidor falso no loopback
 * ({@link ServicoFalso}). Portado de test_spec40_servico_testar.py (24) e de test_painel_api.py (testar). O serviço de
 * teste tem {@code permite_rede_interna=1} (o dono liga) para chegar ao loopback; a guarda de rede em si está em
 * {@link RedeSeguraNoTestarTest} e em {@code RedeSeguraTest}.
 *
 * <p>
 * Interface de produção esperada: a resposta é {@code {ok, status, tempo_ms, corpo, erro}}; {@code erro} é o nome da
 * exceção do httpx ({@code NomesDeExcecaoHttpx}) ou a mensagem de {@code RedeSegura.Motivo}; o pedido é um POST sem
 * seguir redirecionamento, com prazo total de 10 s (Apache HttpClient 5, sem retry), e o {@code tempo_ms} sai de um
 * relógio monotônico (o Clock dos testes está parado).
 */
@ExtendWith(OutputCaptureExtension.class)
class TestarServicoTest extends BaseDePainel {

	private static final ServicoFalso falso = ServicoFalso.compartilhado();
	private static final String SEGREDO_AUTH = "Bearer segredo-do-servico-XYZ";
	private static final String SEGREDO_CHAVE = "chave-servico-123";
	private static final Map<String, String> HEADERS = Map.of("Authorization", SEGREDO_AUTH, "X-Api-Key", SEGREDO_CHAVE);
	private static final String EMOJI = "🎉";

	enum Modo {
		COM_ID, SEM_ID
	}

	@BeforeEach
	void zerarOServico() {
		falso.zerar();
	}

	@AfterEach
	void nenhumEnvioDeWhatsApp() {
		assertThat(contar("SELECT count(*) FROM mensagem")).as("o teste nunca grava mensagem").isZero();
		assertThat(evo.pedidos()).as("o reply do serviço nunca vai ao WhatsApp").isEmpty();
	}

	// --- ajudantes ---

	private MvcResult testar(Modo modo, String url, Map<String, String> headers, String token) {
		if (modo == Modo.COM_ID) {
			long id = servico("S-" + System.nanoTime(), url, paraJson(headers), 1, 1);
			return semCorpo("POST", "/api/servicos/" + id + "/testar", token);
		}
		return json("POST", "/api/servicos/testar", token,
				mapa("nome", "Novo", "webhook_url", url, "headers", headers, "permite_rede_interna", true));
	}

	private MvcResult testar(Modo modo, String caminho) {
		return testar(modo, falso.url(caminho), HEADERS, tokenDoDono());
	}

	private JsonNode resposta(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var c = corpo(r);
		assertThat(chaves(c)).containsExactlyInAnyOrder("ok", "status", "tempo_ms", "corpo", "erro");
		assertThat(c.get("ok").isBoolean()).isTrue();
		assertThat(c.get("tempo_ms").isIntegralNumber()).as("tempo_ms é inteiro").isTrue();
		assertThat(c.get("tempo_ms").asLong()).isGreaterThanOrEqualTo(0);
		return c;
	}

	// --- sucesso e o ping ---

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_ok_devolve_o_formato_e_manda_o_ping_do_python_com_os_headers(Modo modo) {
		var c = resposta(testar(modo, "/ok"));
		assertThat(c.get("ok").asBoolean()).isTrue();
		assertThat(c.get("status").asInt()).isEqualTo(200);
		assertThat(c.get("erro").isNull()).isTrue();
		assertThat(JSON.readTree(c.get("corpo").asString()).get("reply").asString()).isEqualTo("pong");
		var pedidos = falso.pedidos();
		assertThat(pedidos).hasSize(1);
		var p = pedidos.getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/ok");
		assertThat(p.header("authorization")).isEqualTo(SEGREDO_AUTH);
		assertThat(p.header("x-api-key")).isEqualTo(SEGREDO_CHAVE);
		assertThat(p.header("content-type")).startsWith("application/json");
		var ping = p.json();
		assertThat(chaves(ping)).containsExactlyInAnyOrder("tipo", "jid", "tipo_jid", "autor_jid", "autor_nome", "texto",
				"mensagem_id", "timestamp");
		assertThat(ping.get("tipo").asString()).isEqualTo("ping");
		assertThat(ping.get("texto").asString()).isEqualTo("ping");
		for (String nulo : List.of("jid", "tipo_jid", "autor_jid", "autor_nome", "mensagem_id")) {
			assertThat(ping.get(nulo).isNull()).as(nulo).isTrue();
		}
		assertThat(ping.get("timestamp").isIntegralNumber()).isTrue();
		// port: test_ca40_5_ok_sem_gravar_e_manda_ping_com_headers, test_testar_ok_manda_ping_com_headers
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_o_timestamp_do_ping_e_o_do_clock_em_segundos_inteiros(Modo modo) {
		long esperado = relogio.instant().getEpochSecond();
		testar(modo, "/ok");
		assertThat(falso.pedidos().getFirst().json().get("timestamp").asLong()).isEqualTo(esperado);
		relogio.avancar(Duration.ofSeconds(90));
		falso.zerar();
		testar(modo, "/ok");
		assertThat(falso.pedidos().getFirst().json().get("timestamp").asLong()).isEqualTo(esperado + 90);
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_o_tempo_ms_e_medido_por_relogio_monotonico_e_nao_pelo_clock_parado(Modo modo) {
		var c = resposta(testar(modo, "/lento"));
		assertThat(c.get("ok").asBoolean()).isTrue();
		assertThat(c.get("tempo_ms").asLong()).as("o servidor demorou 1,2 s; o Clock está parado").isBetween(1_100L, 5_000L);
	}

	@Test
	void ca05_12_com_id_o_servico_inativo_tambem_e_testado() {
		long id = servico("Inativo", falso.url("/ok"), "{}", 0, 1);
		var c = resposta(semCorpo("POST", "/api/servicos/" + id + "/testar", tokenDoDono()));
		assertThat(c.get("ok").asBoolean()).isTrue();
		assertThat(falso.pedidos()).hasSize(1);
		// port: test_testar_servico_inativo_tambem_testa
	}

	// --- status e redirecionamento ---

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_status_de_erro_vira_ok_false_com_o_status_e_o_corpo_e_sem_erro(Modo modo) {
		for (int status : new int[] { 400, 401, 404, 500, 502, 503 }) {
			var c = resposta(testar(modo, "/status/" + status));
			assertThat(c.get("ok").asBoolean()).as("" + status).isFalse();
			assertThat(c.get("status").asInt()).isEqualTo(status);
			assertThat(c.get("erro").isNull()).isTrue();
			assertThat(c.get("corpo").asString()).isEqualTo("falhou");
		}
		// port: test_ca40_5_status_de_erro, test_testar_status_de_erro
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_redirecionamento_3xx_nao_e_seguido_e_volta_como_ok_false_com_o_status(Modo modo) {
		for (int status : new int[] { 301, 302, 307, 308 }) {
			falso.zerar();
			var c = resposta(testar(modo, "/redirect/" + status));
			assertThat(c.get("ok").asBoolean()).as("" + status).isFalse();
			assertThat(c.get("status").asInt()).isEqualTo(status);
			assertThat(c.get("erro").isNull()).isTrue();
			assertThat(c.get("corpo").asString()).isEqualTo("movido");
			assertThat(falso.pedidos()).as("só o primeiro pedido: o Location não é seguido").hasSize(1);
			assertThat(falso.pedidos().getFirst().caminho()).isEqualTo("/redirect/" + status);
		}
		// port: test_ca41_5_redirect_nao_e_seguido_para_o_interno
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_204_sem_corpo_e_ok_true_com_corpo_vazio(Modo modo) {
		var c = resposta(testar(modo, "/vazio"));
		assertThat(c.get("ok").asBoolean()).isTrue();
		assertThat(c.get("status").asInt()).isEqualTo(204);
		assertThat(c.get("corpo").asString()).isEmpty();
		assertThat(c.get("erro").isNull()).isTrue();
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_resposta_binaria_nao_derruba_e_o_corpo_e_o_texto_com_substituicao(Modo modo) {
		var c = resposta(testar(modo, "/binario"));
		assertThat(c.get("status").asInt()).isEqualTo(200);
		assertThat(c.get("corpo").asString()).startsWith("�").contains("lixo");
		// port: test_ca40_5_resposta_nao_json_ou_estranha
	}

	// --- truncamento ---

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_o_corpo_vem_truncado_em_4000_caracteres(Modo modo) {
		assertThat(resposta(testar(modo, "/grande")).get("corpo").asString()).hasSize(4000);
		assertThat(resposta(testar(modo, "/bytes/4000")).get("corpo").asString()).hasSize(4000);
		assertThat(resposta(testar(modo, "/bytes/4001")).get("corpo").asString()).hasSize(4000);
		assertThat(resposta(testar(modo, "/bytes/3999")).get("corpo").asString()).hasSize(3999);
		assertThat(resposta(testar(modo, "/bytes/10")).get("corpo").asString()).isEqualTo("a".repeat(10));
		// port: test_ca40_5_resposta_enorme_truncada, test_testar_resposta_enorme_truncada
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_o_corte_conta_pontos_de_codigo_como_o_python_e_nunca_parte_um_emoji(Modo modo) {
		var corpo = resposta(testar(modo, "/emoji")).get("corpo").asString();
		assertThat(PythonTexto.tamanho(corpo)).isEqualTo(4000);
		assertThat(corpo).isEqualTo(EMOJI.repeat(4000));
		assertThat(PythonTexto.temSurrogateSolto(corpo)).isFalse();
	}

	// --- falhas de rede: o nome da exceção do httpx ---

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_conexao_recusada_da_connect_error_sem_espaco_e_sem_status_nem_corpo(Modo modo) {
		var c = resposta(testar(modo, ServicoFalso.urlFechada() + "/hook", HEADERS, tokenDoDono()));
		assertThat(c.get("ok").asBoolean()).isFalse();
		assertThat(c.get("status").isNull()).isTrue();
		assertThat(c.get("corpo").isNull()).isTrue();
		assertThat(c.get("erro").asString()).isEqualTo("ConnectError");
		// port: test_testar_servico_fora, test_ca40_5_servico_fora_erro_tratado
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_servidor_que_fecha_sem_responder_da_remote_protocol_error(Modo modo) {
		var c = resposta(testar(modo, "/derrubar"));
		assertThat(c.get("ok").asBoolean()).isFalse();
		assertThat(c.get("status").isNull()).isTrue();
		assertThat(c.get("corpo").isNull()).isTrue();
		assertThat(c.get("erro").asString()).isEqualTo("RemoteProtocolError");
		assertThat(falso.pedidos()).as("sem retry: um pedido só").hasSize(1);
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_o_servidor_que_trava_passa_do_prazo_total_de_10_s_e_da_timeout_error(Modo modo) {
		long inicio = System.nanoTime();
		var c = resposta(testar(modo, "/silencio"));
		long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
		assertThat(c.get("ok").asBoolean()).isFalse();
		assertThat(c.get("status").isNull()).isTrue();
		assertThat(c.get("corpo").isNull()).isTrue();
		assertThat(c.get("erro").asString()).isEqualTo("TimeoutError");
		assertThat(ms).as("prazo total de 10 s").isBetween(9_500L, 14_000L);
		assertThat(c.get("tempo_ms").asLong()).isBetween(9_500L, 14_000L);
		assertThat(falso.pedidos()).as("sem retry").hasSize(1);
		// port: test_ca40_5_timeout_total_real, test_testar_timeout_total_real
	}

	@Test
	void ca05_12_o_prazo_e_total_e_nao_por_leitura_o_servidor_que_goteja_tambem_estoura_em_10_s() {
		long inicio = System.nanoTime();
		var c = resposta(testar(Modo.COM_ID, "/gotejar"));
		long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
		assertThat(c.get("ok").asBoolean()).isFalse();
		assertThat(c.get("erro").asString()).isEqualTo("TimeoutError");
		assertThat(ms).as("1 byte a cada 0,5 s nunca estoura uma leitura; só o prazo total pega").isBetween(9_500L, 14_000L);
	}

	@Test
	void ca05_12_headers_json_corrompido_no_banco_vira_erro_tratado_sem_500() {
		long id = servico("Quebrado", falso.url("/ok"), "{nao json", 1, 1);
		var c = resposta(semCorpo("POST", "/api/servicos/" + id + "/testar", tokenDoDono()));
		assertThat(c.get("ok").asBoolean()).isFalse();
		assertThat(c.get("status").isNull()).isTrue();
		assertThat(c.get("erro").asString()).isNotBlank().doesNotContain(" ");
		assertThat(falso.pedidos()).isEmpty();
		// port: test_testar_headers_json_corrompido_no_banco
	}

	// --- nada vaza ---

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_nem_a_resposta_nem_o_log_nem_o_banco_trazem_os_headers_nem_a_chave_da_url(Modo modo, CapturedOutput saida) {
		String token = "tokenquery-" + System.nanoTime();
		String url = ServicoFalso.urlFechada() + "/rota-secreta?token=" + token;
		var r = testar(modo, url, HEADERS, tokenDoDono());
		var c = resposta(r);
		assertThat(c.get("erro").asString()).isEqualTo("ConnectError");
		for (String proibido : List.of(SEGREDO_AUTH, "segredo-do-servico", SEGREDO_CHAVE, token, "rota-secreta")) {
			assertThat(texto(r)).doesNotContain(proibido);
			assertThat(saida.getAll()).as("log: " + proibido).doesNotContain(proibido);
		}
		assertThat(c.get("erro").asString()).doesNotContain(" ");
		if (modo == Modo.SEM_ID) {
			assertThat(despejoDoBanco()).doesNotContain("segredo-do-servico").doesNotContain(SEGREDO_CHAVE);
		}
		// port: test_ca40_5_segredos_nunca_na_resposta_nem_no_log, test_ca41_14_resposta_e_log_do_teste_recusado_nao_trazem_segredos
	}

	@ParameterizedTest
	@EnumSource(Modo.class)
	void ca05_12_a_resposta_nao_ecoa_os_headers_do_servico_nem_os_do_pedido(Modo modo) {
		var r = testar(modo, "/cookie");
		assertThat(status(r)).isEqualTo(200);
		assertThat(r.getResponse().getHeaderNames().stream().map(String::toLowerCase)).doesNotContain("set-cookie");
		assertThat(texto(r)).doesNotContain(SEGREDO_AUTH).doesNotContain("sess=abc");
		// port: test_testar_resposta_nao_ecoa_headers_do_servico
	}

	// --- sem salvar: não grava nada ---

	@Test
	void ca05_12_sem_salvar_nao_grava_nem_altera_servico_e_e_idempotente() {
		long id = servico("Existente", "http://velho.exemplo.test/hook", "{\"X-Velho\": \"v\"}", 1, 0);
		var antes = linhaDoServico(id);
		long n = contarServicos();
		for (int i = 0; i < 3; i++) {
			var c = resposta(testar(Modo.SEM_ID, "/ok"));
			assertThat(c.get("ok").asBoolean()).isTrue();
		}
		assertThat(contarServicos()).isEqualTo(n);
		assertThat(linhaDoServico(id)).isEqualTo(antes);
		assertThat(falso.pedidos()).hasSize(3);
		// port: test_ca40_5_nao_altera_servico_existente_nem_a_contagem
	}

	@Test
	void ca05_12_com_id_o_servico_salvo_tambem_nao_e_alterado() {
		long id = servico("Existente", falso.url("/ok"), "{\"X-Velho\": \"v\"}", 1, 1);
		var antes = linhaDoServico(id);
		resposta(semCorpo("POST", "/api/servicos/" + id + "/testar", tokenDoDono()));
		resposta(semCorpo("POST", "/api/servicos/" + id + "/testar", tokenDoDono()));
		assertThat(falso.pedidos()).hasSize(2);
		assertThat(linhaDoServico(id)).isEqualTo(antes);
		assertThat(contarServicos()).isEqualTo(1);
	}

	@Test
	void ca05_12_sem_salvar_o_nome_vai_ate_120_e_o_padrao_e_aceito() {
		for (String nome : new String[] { "n".repeat(120), EMOJI.repeat(120), "Serviço مرحبا " + EMOJI, "" }) {
			var r = json("POST", "/api/servicos/testar", tokenDoDono(),
					mapa("nome", nome, "webhook_url", falso.url("/ok"), "permite_rede_interna", true));
			assertThat(status(r)).as(nome.length() + "").isEqualTo(200);
		}
		var semNome = json("POST", "/api/servicos/testar", tokenDoDono(),
				mapa("webhook_url", falso.url("/ok"), "permite_rede_interna", true));
		assertThat(status(semNome)).isEqualTo(200);
		assertThat(corpo(semNome).get("ok").asBoolean()).isTrue();
		for (String nome : new String[] { "x".repeat(121), EMOJI.repeat(121) }) {
			var r = json("POST", "/api/servicos/testar", tokenDoDono(),
					mapa("nome", nome, "webhook_url", falso.url("/ok"), "permite_rede_interna", true));
			espera422(r, "string_too_long", "String should have at most 120 characters", "body", "nome");
		}
		assertThat(falso.pedidos()).hasSize(5);
		assertThat(contarServicos()).isZero();
		// port: test_ca40_5_nome_enorme_vazio_ou_unicode, test_ca40_5_sem_headers_e_sem_nome
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"nome\": \"x\"}", "[]", "\"texto\"", "{\"webhook_url\": 5}",
			"{\"webhook_url\": \"http://a.exemplo.test\", \"headers\": \"x\"}",
			"{\"webhook_url\": \"http://a.exemplo.test\", \"headers\": {\"A\": 1}}",
			"{\"webhook_url\": \"http://a.exemplo.test\", \"headers\": [1]}" })
	void ca05_12_sem_salvar_corpo_malformado_da_422_e_nada_sai(String corpo) {
		var r = json("POST", "/api/servicos/testar", tokenDoDono(), corpo);
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(falso.pedidos()).isEmpty();
		// port: test_ca40_5_corpo_malformado_422
	}

	@ParameterizedTest
	@ValueSource(strings = { "ftp://x", "javascript:alert(1)", "servico.invalid/hook", "//x.exemplo.test", " http://x.exemplo.test",
			"file:///etc/passwd", "" })
	void ca05_12_sem_salvar_url_fora_do_padrao_da_422_sem_chamar(String url) {
		espera422(json("POST", "/api/servicos/testar", tokenDoDono(), mapa("nome", "x", "webhook_url", url)),
				"string_pattern_mismatch", "String should match pattern '^https?://'", "body", "webhook_url");
		assertThat(falso.pedidos()).isEmpty();
	}

	@Test
	void ca05_12_sem_salvar_headers_invalidos_dao_422_sem_chamar_nem_gravar() {
		var duplicado = new LinkedHashMap<String, String>();
		duplicado.put("X-A", "v");
		duplicado.put("x-a", "w");
		List<Map<String, String>> ruins = List.of(Map.of("Host", "x"), Map.of("Content-Length", "1"), Map.of("bad name", "v"),
				Map.of("X-A", "   "), Map.of("X-A", "açaí"), Map.of("X-A", EMOJI),
				Map.of("X-A", "a\r\nInjetado: 1"), Map.of("X-A", "a\u0000b"), Map.of("", "v"), duplicado);
		for (var h : ruins) {
			var r = json("POST", "/api/servicos/testar", tokenDoDono(),
					mapa("nome", "x", "webhook_url", falso.url("/ok"), "headers", h, "permite_rede_interna", true));
			assertThat(status(r)).as(h.toString()).isEqualTo(422);
		}
		assertThat(falso.pedidos()).isEmpty();
		assertThat(contarServicos()).isZero();
		// port: test_ca40_5_headers_invalidos_422
	}

	@Test
	void ca05_12_sem_salvar_a_422_do_header_nao_ecoa_segredos_nem_loga(CapturedOutput saida) {
		var r = json("POST", "/api/servicos/testar", tokenDoDono(), mapa("nome", "x", "webhook_url", falso.url("/ok"),
				"headers", Map.of("Authorization", SEGREDO_AUTH, "bad name", SEGREDO_CHAVE)));
		assertThat(status(r)).isEqualTo(422);
		for (String segredo : List.of(SEGREDO_AUTH, SEGREDO_CHAVE, "segredo-do-servico", "chave-servico")) {
			assertThat(texto(r)).doesNotContain(segredo);
			assertThat(saida.getAll()).doesNotContain(segredo);
		}
		// port: test_ca40_5_nome_de_header_invalido_422_sem_segredo_na_resposta_nem_no_log
	}

	@Test
	void ca05_12_sem_salvar_muitos_headers_enormes_nao_da_500() {
		var muitos = new LinkedHashMap<String, String>();
		for (int i = 0; i < 300; i++) {
			muitos.put("X-H" + i, "v".repeat(200));
		}
		var r = json("POST", "/api/servicos/testar", tokenDoDono(),
				mapa("nome", "x", "webhook_url", falso.url("/ok"), "headers", muitos, "permite_rede_interna", true));
		assertThat(status(r)).isIn(200, 413, 422);
		assertThat(contarServicos()).isZero();
		// port: test_ca40_5_headers_enormes
	}

	// --- com id: 404 e 422 ---

	@Test
	void ca05_12_com_id_inexistente_da_404_e_id_fora_da_faixa_da_422_sem_pedido() {
		espera(semCorpo("POST", "/api/servicos/9999/testar", tokenDoDono()), 404, "Serviço não encontrado");
		for (String id : new String[] { "0", "-1", "9223372036854775808", "abc" }) {
			assertThat(status(semCorpo("POST", "/api/servicos/" + id + "/testar", tokenDoDono()))).as(id).isEqualTo(422);
		}
		assertThat(falso.pedidos()).isEmpty();
		// port: test_testar_id_ruim
	}

	@Test
	void ca05_12_get_na_rota_literal_testar_nao_e_200() {
		assertThat(status(semCorpo("GET", "/api/servicos/testar", tokenDoDono()))).isIn(404, 405, 422);
		// port: test_ca40_5_get_na_rota_literal_nao_e_200
	}

	// --- sessão e permissão (o resto está em PermissoesDoPainel*) ---

	@Test
	void ca05_12_sem_token_ou_token_ruim_da_401_e_nada_sai() {
		long id = servico("S", falso.url("/ok"), "{}", 1, 1);
		espera(json("POST", "/api/servicos/testar", null, mapa("webhook_url", falso.url("/ok"))), 401, AUSENTE);
		espera(semCorpo("POST", "/api/servicos/" + id + "/testar", null), 401, AUSENTE);
		for (String ruim : new String[] { "lixo", "Basic abc", "" }) {
			assertThat(status(semCorpo("POST", "/api/servicos/" + id + "/testar", ruim))).as(ruim).isEqualTo(401);
		}
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-10))), SEGREDO);
		assertThat(status(semCorpo("POST", "/api/servicos/" + id + "/testar", expirado))).isEqualTo(401);
		assertThat(falso.pedidos()).isEmpty();
	}

	@Test
	void ca05_12_o_usuario_com_editar_testa_o_servico_salvo_com_o_que_o_dono_gravou() {
		long id = servico("S", falso.url("/ok"), "{}", 1, 1);
		String editor = usuario("editor", Map.of("servicos", "editar"));
		var c = resposta(semCorpo("POST", "/api/servicos/" + id + "/testar", editor));
		assertThat(c.get("ok").asBoolean()).isTrue();
		assertThat(falso.pedidos()).hasSize(1);
		// port: test_ca41_8_usuario_testa_com_id_vale_o_gravado
	}

	@Test
	void ca05_12_o_usuario_testa_sem_id_e_o_permite_rede_interna_enviado_e_ignorado() {
		String editor = usuario("editor", Map.of("servicos", "editar"));
		var r = json("POST", "/api/servicos/testar", editor,
				mapa("nome", "T", "webhook_url", falso.url("/ok"), "permite_rede_interna", true));
		var c = resposta(r);
		assertThat(c.get("ok").asBoolean()).isFalse();
		assertThat(c.get("status").isNull()).isTrue();
		assertThat(c.get("corpo").isNull()).isTrue();
		assertThat(c.get("erro").asString()).isEqualTo(FaixasInternas.MSG_INTERNO);
		assertThat(falso.pedidos()).isEmpty();
		// port: test_ca41_8_usuario_testa_sem_id_e_o_valor_e_ignorado
	}

	@Test
	void ca05_12_com_corpo_no_testar_com_id_o_corpo_nao_libera_nada() {
		long id = servico("s3", falso.url("/ok"), "{}", 1, 0);
		String editor = usuario("editor", Map.of("servicos", "editar"));
		var r = json("POST", "/api/servicos/" + id + "/testar", editor, "{\"permite_rede_interna\": true}");
		var c = resposta(r);
		assertThat(c.get("erro").asString()).isEqualTo(FaixasInternas.MSG_INTERNO);
		assertThat(falso.pedidos()).isEmpty();
		// port: test_ca41_8_usuario_com_corpo_no_testar_com_id_nao_libera
	}

	@Test
	void ca05_12_o_dono_sem_id_com_o_campo_alcanca_o_loopback_e_sem_o_campo_e_recusado() {
		var liberado = resposta(testar(Modo.SEM_ID, "/ok"));
		assertThat(liberado.get("ok").asBoolean()).isTrue();
		var r = json("POST", "/api/servicos/testar", tokenDoDono(), mapa("nome", "T", "webhook_url", falso.url("/ok")));
		assertThat(resposta(r).get("erro").asString()).isEqualTo(FaixasInternas.MSG_INTERNO);
		assertThat(falso.pedidos()).hasSize(1);
		// port: test_ca41_7_teste_sem_id_do_dono_libera_interno
	}
}
