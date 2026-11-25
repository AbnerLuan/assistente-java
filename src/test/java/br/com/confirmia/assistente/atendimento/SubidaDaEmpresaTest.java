package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor.ErroConfiguracao;
import br.com.confirmia.assistente.canal.LogDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CA13.1, CA13.2, CA13.20 e a D3 pela SUBIDA do contexto (ATENDIMENTO): a variável errada derruba com {@code ErroConfiguracao} e o texto do
 * Python, sem o valor, na exceção, no stderr e no log; a primeira mensagem é a do primeiro módulo (URL, concorrência, modo/gateway, o resto);
 * as variáveis válidas sobem, inclusive hosts de nome qualquer, IP privado e loopback, sem resolver DNS.
 */
@Timeout(300)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class SubidaDaEmpresaTest {

	private static final String SENTINELA = "SENTINELA-DA-SENHA-9f3a";
	private static final String MSG_URL = "ATENDIMENTO_LLM_URL precisa começar com https:// ou http:// e ter o endereço do endpoint da empresa "
			+ "(ou ficar vazia, com o endpoint desligado)";

	/** Sobe esperando falha; devolve a pilha de mensagens e confere que nada vazou no stderr, no stdout nem no log. */
	private String falhar(String perfil, Map<String, String> ambiente, String... segredos) {
		var antesErr = System.err;
		var antesOut = System.out;
		var err = new ByteArrayOutputStream();
		var out = new ByteArrayOutputStream();
		System.setErr(new PrintStream(err, true));
		System.setOut(new PrintStream(out, true));
		try (var log = new LogDeTeste()) {
			var e = org.assertj.core.api.Assertions.catchThrowable(() -> SubidaDaEmpresa.subir(perfil, ambiente).close());
			assertThat(e).as("a subida precisa cair").isNotNull();
			String pilha = SubidaDoAtendimento.pilha(e);
			for (String s : segredos) {
				if (s == null) {
					continue; // caso sem a variável: não há valor a procurar
				}
				assertThat(pilha).doesNotContain(s);
				assertThat(err.toString()).doesNotContain(s);
				assertThat(out.toString()).doesNotContain(s);
				assertThat(log.tudo()).doesNotContain(s);
			}
			assertThat(pilha).contains("ErroConfiguracao");
			return pilha;
		}
		finally {
			System.setErr(antesErr);
			System.setOut(antesOut);
		}
	}

	static Stream<Arguments> urlsRuins() {
		return Stream.of(
				Arguments.of("sem esquema", "ia.empresa.invalid/" + SENTINELA, MSG_URL),
				Arguments.of("ftp", "ftp://ia.empresa.invalid/" + SENTINELA, MSG_URL),
				Arguments.of("sem host", "https:///" + SENTINELA, MSG_URL),
				Arguments.of("senha com dois arrobas", "https://usuario:" + SENTINELA + "@x@ia.invalid/b", null),
				Arguments.of("arroba no caminho", "https://usuario:senha@ia.invalid/" + SENTINELA + "@x", null),
				Arguments.of("porta invalida", "https://ia.invalid:99999/" + SENTINELA, null),
				Arguments.of("query com a sentinela", "https://ia.invalid/base?k=" + SENTINELA, null),
				Arguments.of("fragmento", "https://ia.invalid/base#" + SENTINELA, null),
				Arguments.of("query vazia", "https://ia.invalid/base?", null),
				Arguments.of("fragmento vazio", "https://ia.invalid/base#", null),
				Arguments.of("senha com interrogacao", "https://usuario:" + SENTINELA + "?x@ia.invalid/b", null));
	}

	// port: test_spec17_integracao.py::test_subida_recusa_url_*, test_ca28_2_subida_do_atendimento_falha_sem_mostrar_valor
	@ParameterizedTest(name = "ca13_1_url {0}")
	@MethodSource("urlsRuins")
	void ca13_1_url_do_sincrono_invalida_derruba_a_subida_sem_o_valor_na_excecao_no_stderr_nem_no_log(String nome, String url, String mensagem) {
		var amb = new LinkedHashMap<String, String>();
		amb.put("ATENDIMENTO_LLM_URL", url);
		String pilha = falhar("ATENDIMENTO", amb, SENTINELA);
		if (mensagem != null) {
			assertThat(pilha).contains(mensagem);
		}
		else {
			assertThat(pilha).contains("ATENDIMENTO_LLM_URL");
		}
	}

	static Stream<Arguments> gatewayRuim() {
		var l = new java.util.ArrayList<Arguments>();
		for (String nome : new String[]{"modo_invalido", "gateway_com_nuvem", "gateway_com_url_v1", "gateway_com_auth_v1", "falta_ATENDIMENTO_GATEWAY_URL",
				"vazia_ATENDIMENTO_GATEWAY_CLIENT_SECRET", "falta_ATENDIMENTO_URL_PUBLICA", "sincrono_com_gateway_url", "sincrono_com_client_secret",
				"sincrono_modo_vazio_com_gateway", "url_http", "url_com_credencial", "url_com_query", "url_porta_invalida", "chave_urlsafe", "chave_31_bytes",
				"token_curto", "token_caractere", "publica_com_caminho", "publica_http"}) {
			l.add(Arguments.of(nome, Oraculo13a.secao("ler_config_invalidas").get(nome)));
		}
		return l.stream();
	}

	// port: test_spec28_gateway.py::test_ca28_2_subida_do_atendimento_falha_sem_mostrar_valor
	@ParameterizedTest(name = "ca13_2_subida {0}")
	@MethodSource("gatewayRuim")
	void ca13_2_gateway_incoerente_derruba_a_subida_com_o_texto_do_python_sem_o_valor(String nome, JsonNode caso) {
		var amb = new LinkedHashMap<String, String>();
		caso.get("ambiente").properties().forEach(e -> {
			if (!e.getKey().equals("WEBHOOK_SECRET")) {
				amb.put(e.getKey(), e.getValue().asString());
			}
		});
		String pilha = falhar("ATENDIMENTO", amb, Oraculo13a.MARCA, Oraculo13a.texto(caso.get("ambiente").get("ATENDIMENTO_GATEWAY_CHAVE")));
		assertThat(pilha).contains(caso.get("erro").asString());
	}

	@Test
	void ca13_2_token_igual_ao_webhook_secret_do_processo_derruba_a_subida() {
		var amb = new LinkedHashMap<String, String>();
		gatewayValido().forEach(amb::put);
		amb.put("ATENDIMENTO_GATEWAY_RETORNO_TOKEN", "segredo-webhook-sintetico-dos-testes-0123456789");
		String pilha = falhar("ATENDIMENTO", amb, "segredo-webhook-sintetico-dos-testes-0123456789");
		assertThat(pilha).contains("ATENDIMENTO_GATEWAY_RETORNO_TOKEN precisa ser diferente do WEBHOOK_SECRET e do ATENDIMENTO_GATEWAY_CLIENT_SECRET");
	}

	private static Map<String, String> gatewayValido() {
		var amb = new LinkedHashMap<String, String>();
		amb.put("ATENDIMENTO_LLM_MODO", "gateway");
		amb.put("ATENDIMENTO_GATEWAY_URL", "https://127.0.0.1:19303/api/base/");
		amb.put("ATENDIMENTO_GATEWAY_CLIENT_ID", GatewayFalso.CLIENT_ID);
		amb.put("ATENDIMENTO_GATEWAY_CLIENT_SECRET", GatewayFalso.CLIENT_SECRET);
		amb.put("ATENDIMENTO_GATEWAY_CHAVE", GatewayFalso.CHAVE_B64);
		amb.put("ATENDIMENTO_GATEWAY_RETORNO_TOKEN", GatewayFalso.RETORNO_TOKEN);
		amb.put("ATENDIMENTO_URL_PUBLICA", GatewayFalso.URL_PUBLICA + "/");
		return amb;
	}

	// port: test_spec28_gateway.py::test_ca28_2_configuracoes_validas, test_ca28_23_concorrencia_fora_da_faixa (a ordem da D3)
	@Test
	void ca13_2_com_mais_de_uma_variavel_errada_sai_a_mensagem_do_primeiro_na_ordem_da_d3() {
		var amb = new LinkedHashMap<String, String>();
		amb.put("ATENDIMENTO_LLM_MODO", "xyz");
		amb.put("ATENDIMENTO_LLM_CONCORRENCIA", "999");
		amb.put("ATENDIMENTO_LLM_URL", "ftp://x");
		amb.put("ATENDIMENTO_PROVEDOR", "lixo");
		assertThat(falhar("ATENDIMENTO", amb)).contains(MSG_URL).doesNotContain("ATENDIMENTO_LLM_CONCORRENCIA precisa");
		amb.remove("ATENDIMENTO_LLM_URL");
		assertThat(falhar("ATENDIMENTO", amb)).contains("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 50")
				.doesNotContain("ATENDIMENTO_LLM_MODO precisa");
		amb.remove("ATENDIMENTO_LLM_CONCORRENCIA");
		assertThat(falhar("ATENDIMENTO", amb)).contains("ATENDIMENTO_LLM_MODO precisa ser sincrono ou gateway").doesNotContain("ATENDIMENTO_PROVEDOR precisa");
		amb.remove("ATENDIMENTO_LLM_MODO");
		assertThat(falhar("ATENDIMENTO", amb)).contains("ATENDIMENTO_PROVEDOR precisa ser empresa ou nuvem");
	}

	@Test
	void ca13_2_valores_validos_sobem_e_a_config_fica_como_o_python_le() {
		var amb = new LinkedHashMap<String, String>();
		amb.put("ATENDIMENTO_LLM_MODO", " sincrono ");
		amb.put("ATENDIMENTO_LLM_URL", " http://127.0.0.1:19302/base/ ");
		try (var ctx = SubidaDaEmpresa.subir("ATENDIMENTO", amb)) {
			var cfg = ctx.getBean(ConfigDaEmpresa.class);
			assertThat(cfg.modo()).isEqualTo("sincrono");
			assertThat(cfg.urlLlm()).isEqualTo("http://127.0.0.1:19302/base");
			assertThat(ctx.getBean(EmpresaDoAtendimentoReal.class).configurado()).isTrue();
			assertThat(ctx.getBean(EmpresaDoAtendimentoReal.class).gatewayAtivo()).isFalse();
			assertThat(ctx.getBean(EmpresaDoAtendimentoReal.class).transporte()).isEqualTo("sincrono");
		}
		try (var ctx = SubidaDaEmpresa.subir("ATENDIMENTO", gatewayValido())) {
			var cfg = ctx.getBean(ConfigDaEmpresa.class);
			assertThat(cfg.gatewayUrl()).isEqualTo("https://127.0.0.1:19303/api/base");
			assertThat(cfg.urlPublica()).isEqualTo("https://atendimento.exemplo.invalid");
			var real = ctx.getBean(EmpresaDoAtendimentoReal.class);
			assertThat(real.gatewayAtivo()).isTrue();
			assertThat(real.configurado()).as("no gateway está configurado mesmo sem ATENDIMENTO_LLM_URL").isTrue();
			assertThat(real.transporte()).isEqualTo("gateway");
		}
	}

	@Test
	void ca13_2_sem_nenhuma_variavel_a_empresa_nao_esta_configurada() {
		try (var ctx = SubidaDaEmpresa.subir("ATENDIMENTO", Map.of())) {
			var real = ctx.getBean(EmpresaDoAtendimentoReal.class);
			assertThat(real.configurado()).isFalse();
			assertThat(real.gatewayAtivo()).isFalse();
			assertThat(real.transporte()).isEqualTo("sincrono");
		}
	}

	// port: test_spec17_integracao.py::test_ler_url_aceita_loopback_e_ip_privado (CA13.20, D8: sem rede segura nas URLs da empresa)
	@ParameterizedTest(name = "ca13_20_url {0}")
	@ValueSource(strings = {"http://127.0.0.1:19302/base", "http://10.0.0.5:8080/base", "http://192.168.1.10/base", "https://empresa-qualquer.test/base",
			"http://localhost:9/x", "https://ia.empresa.invalid", "http://169.254.169.254/latest"})
	void ca13_20_url_no_loopback_em_ip_privado_ou_de_nome_qualquer_sobe_sem_resolver_dns(String url) {
		long inicio = System.nanoTime();
		try (var ctx = SubidaDaEmpresa.subir("ATENDIMENTO", Map.of("ATENDIMENTO_LLM_URL", url))) {
			assertThat(ctx.getBean(EmpresaDoAtendimentoReal.class).configurado()).isTrue();
		}
		assertThat(java.time.Duration.ofNanos(System.nanoTime() - inicio)).as("sem resolução de nome na subida").isLessThan(java.time.Duration.ofSeconds(60));
	}

	@Test
	void ca13_20_o_gateway_em_ip_privado_ou_loopback_https_tambem_sobe() {
		for (String url : new String[]{"https://127.0.0.1:19303", "https://10.1.2.3:8443/api", "https://gw.empresa.invalid/base"}) {
			var amb = gatewayValido();
			amb.put("ATENDIMENTO_GATEWAY_URL", url);
			try (var ctx = SubidaDaEmpresa.subir("ATENDIMENTO", amb)) {
				assertThat(ctx.getBean(EmpresaDoAtendimentoReal.class).gatewayAtivo()).as(url).isTrue();
			}
		}
	}

	// --- CA13.23 ---

	// port: (novo) CA13.23: o PESSOAL nunca lê as variáveis da empresa
	@Test
	void ca13_23_no_pessoal_valores_invalidos_nao_impedem_a_subida_e_nada_da_empresa_existe() {
		var amb = new LinkedHashMap<String, String>();
		amb.put("ATENDIMENTO_LLM_MODO", "xyz");
		amb.put("ATENDIMENTO_LLM_URL", "ftp://x");
		amb.put("ATENDIMENTO_LLM_CONCORRENCIA", "999");
		amb.put("ATENDIMENTO_GATEWAY_URL", "http://sem-https.test");
		amb.put("ATENDIMENTO_GATEWAY_CHAVE", "nao-e-base64");
		amb.put("ATENDIMENTO_PROVEDOR", "lixo");
		try (var ctx = SubidaDaEmpresa.subir("PESSOAL", amb)) {
			assertThat(ctx.isActive()).isTrue();
			for (Class<?> c : new Class<?>[]{EmpresaDoAtendimentoReal.class, ClienteDoGateway.class, TokenDoGateway.class, ClienteDoEndpoint.class,
					EsperasDoGateway.class, RetornoDoGatewayController.class, ConfigDaEmpresa.class, EsperaDaNovaTentativa.class}) {
				if (c == EsperaDaNovaTentativa.class) {
					continue; // o double de teste é um bean de teste: só os de produção contam
				}
				assertThat(ctx.getBeansOfType(c)).as(c.getSimpleName()).isEmpty();
			}
		}
	}

	@SuppressWarnings("unused")
	private static void naoUsado() throws ErroConfiguracao {
		assertThatThrownBy(() -> {
		});
	}
}
