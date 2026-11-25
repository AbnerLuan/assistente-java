package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA04.12 (D3): sem ADMIN_PASSWORD a aplicação não sobe e a mensagem não leva valor algum (mesmo estilo de subida de
 * numeros/SubidaDaAplicacaoTest); e CA04.11 (a subida falha se uma rota /api/** do Java está fora do catálogo).
 * Portado de test_api.py::test_configuracao_incompleta_503 (aqui vira falha de subida) e
 * test_spec13_permissoes.py::test_ca13_1_*.
 */
@ExtendWith(OutputCaptureExtension.class)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class ConfiguracaoDaSubidaTest {

	private static final AtomicInteger SEQ = new AtomicInteger();
	private static final String JWT_FORTE = "segredo-sintetico-dos-testes-com-mais-de-32-caracteres";

	static ConfigurableApplicationContext subir(Map<String, String> propriedades, Map<String, String> ambiente,
			Class<?>... extras) {
		var args = new ArrayList<String>();
		args.add("--spring.datasource.url=" + PostgresDeTeste.migrado().url());
		args.add("--server.port=0");
		args.add("--spring.main.banner-mode=off");
		propriedades.forEach((k, v) -> args.add("--" + k + "=" + v));
		var env = new StandardEnvironment() {
			@Override
			public Map<String, Object> getSystemEnvironment() {
				var mapa = new HashMap<>(super.getSystemEnvironment());
				mapa.putAll(ambiente);
				return mapa;
			}
		};
		return new SpringApplicationBuilder(AssistenteApplication.class).sources(extras)
				.web(WebApplicationType.SERVLET)
				.environment(env)
				.run(args.toArray(String[]::new));
	}

	private static Map<String, String> props(String... pares) {
		var m = new LinkedHashMap<String, String>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put(pares[i], pares[i + 1]);
		}
		return m;
	}

	private static String mensagens(Throwable t) {
		var sb = new StringBuilder();
		for (Throwable c = t; c != null; c = c.getCause()) {
			sb.append(c.getClass().getName()).append(": ").append(c.getMessage()).append('\n');
		}
		return sb.toString();
	}

	@Test
	void ca04_12_com_a_senha_do_dono_a_aplicacao_sobe() {
		try (var ctx = subir(props(), Map.of())) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "   ", "\t"})
	void ca04_12_admin_password_vazia_ou_em_branco_derruba_a_subida_sem_valor_algum(String valor, CapturedOutput saida) {
		assertThatThrownBy(() -> subir(props("assistente.admin-password", valor), Map.of())).satisfies(e -> {
			assertThat(mensagens(e)).contains("ADMIN_PASSWORD");
			assertThat(mensagens(e)).doesNotContain(JWT_FORTE).doesNotContain("chave-evolution-falsa");
		});
		assertThat(saida.getAll()).doesNotContain(JWT_FORTE).doesNotContain("chave-evolution-falsa");
	}

	@Test
	void ca04_12_ausente_pelo_caminho_de_producao_derruba_a_subida() {
		// o placeholder do application.properties de produção, sem a variável no ambiente (nem padrão)
		assertThatThrownBy(() -> subir(props("assistente.admin-password", "${ADMIN_PASSWORD}"), Map.of()))
				.satisfies(e -> assertThat(mensagens(e)).contains("ADMIN_PASSWORD").doesNotContain(JWT_FORTE));
	}

	@Test
	void ca04_12_variavel_de_ambiente_vazia_pelo_caminho_de_producao_derruba_a_subida() {
		assertThatThrownBy(() -> subir(props("assistente.admin-password", "${ADMIN_PASSWORD}"),
				Map.of("ADMIN_PASSWORD", ""))).satisfies(e -> assertThat(mensagens(e)).contains("ADMIN_PASSWORD"));
	}

	@Test
	void ca04_12_variavel_de_ambiente_preenchida_pelo_caminho_de_producao_sobe() {
		try (var ctx = subir(props("assistente.admin-password", "${ADMIN_PASSWORD}"),
				Map.of("ADMIN_PASSWORD", "valor-sintetico-do-dono"))) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	@Test
	void ca04_12_jwt_secret_curto_continua_derrubando_a_subida_sem_vazar() {
		// port: test_configuracao_incompleta_503 (segredo com 31 caracteres) e test_segredo_com_32_chars_liga_a_api
		String curto = "Qz9#kWxxxxxxxxxxxxxxxxxxxxxxxxx".substring(0, 31);
		assertThatThrownBy(() -> subir(props("assistente.jwt-secret", curto), Map.of()))
				.satisfies(e -> assertThat(mensagens(e)).contains("JWT_SECRET").doesNotContain(curto));
		try (var ctx = subir(props("assistente.jwt-secret", "s".repeat(32)), Map.of())) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	@Test
	void ca04_12_a_senha_do_dono_nunca_aparece_na_saida_da_subida(CapturedOutput saida) {
		String valor = "valor-secreto-do-dono-0001";
		try (var ctx = subir(props("assistente.admin-password", valor), Map.of())) {
			assertThat(ctx.isRunning()).isTrue();
		}
		assertThat(saida.getAll()).doesNotContain(valor);
	}

	// --- CA04.11: validar(app) de um sentido ---

	/** Sem estereótipo: não é varrida pelo component scan; entra só nas subidas que a pedem como fonte. */
	@org.springframework.web.bind.annotation.RequestMapping
	@org.springframework.web.bind.annotation.ResponseBody
	static class RotaFalsaForaDoCatalogo {
		@org.springframework.web.bind.annotation.GetMapping("/api/rota-nova-sem-catalogo")
		public Map<String, Boolean> rota() {
			return Map.of("aberta", true);
		}
	}

	@org.springframework.web.bind.annotation.RequestMapping
	@org.springframework.web.bind.annotation.ResponseBody
	static class RotaFalsaDeEscritaForaDoCatalogo {
		@org.springframework.web.bind.annotation.PostMapping("/api/usuarios/{id}/promover")
		public Map<String, Boolean> rota() {
			return Map.of("aberta", true);
		}
	}

	@Test
	void ca04_11_rota_nova_de_api_fora_do_catalogo_derruba_a_subida_e_cita_a_rota() {
		// port: test_ca13_1_rota_nova_sem_mapeamento_derruba_a_subida
		assertThatThrownBy(() -> subir(props(), Map.of(), RotaFalsaForaDoCatalogo.class))
				.satisfies(e -> assertThat(mensagens(e)).contains("GET /api/rota-nova-sem-catalogo"));
		assertThatThrownBy(() -> subir(props(), Map.of(), RotaFalsaDeEscritaForaDoCatalogo.class))
				.satisfies(e -> assertThat(mensagens(e)).contains("POST /api/usuarios/{id}/promover"));
	}

	@Test
	void ca04_11_o_inverso_nao_e_erro_rota_do_catalogo_ainda_nao_portada_nao_derruba() {
		// o catálogo traz agentes, serviços, conversas... que o Java ainda não tem: a subida normal já prova (D2)
		try (var ctx = subir(props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance", "atend-teste"),
				Map.of())) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	// --- CA04.12 / garantia 5: "${" dentro do valor de um segredo (o Python usa o os.getenv cru) ---

	/** Variável de ambiente sintética que o valor com "${...}" tenta expandir. */
	private static final String VAR_EXPANSIVEL = "QA_VARIAVEL_EXPANSIVEL";
	private static final String VALOR_EXPANDIDO = "expandido-sintetico";

	/**
	 * Caminho escolhido: o de produção. A linha {@code <chave>=...} do application.properties de MAIN entra como argumento
	 * de linha de comando (que vence o de teste) e o valor perigoso entra só pelo systemEnvironment injetado, como faz
	 * numeros/SubidaDaAplicacaoTest. Assim o teste não depende de como a correção é feita (placeholder escapado,
	 * leitura direta da variável...). Se a linha deixar de existir em main, nada é passado: vale o que o Spring ler da
	 * variável (e o teste falha de modo visível, em vez de passar sem provar nada).
	 */
	private static Map<String, String> linhaDeProducao(String chave) {
		try {
			for (String linha : java.nio.file.Files.readAllLines(java.nio.file.Path.of("src/main/resources/application.properties"))) {
				if (linha.startsWith(chave + "=")) {
					return props(chave, linha.substring(chave.length() + 1));
				}
			}
			return new LinkedHashMap<>();
		}
		catch (java.io.IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
	}

	private static Map<String, String> ambienteCom(String variavel, String valor) {
		return props(variavel, valor, VAR_EXPANSIVEL, VALOR_EXPANDIDO);
	}

	private static String hmacBase64Url(String segredo, String texto) {
		try {
			var mac = javax.crypto.Mac.getInstance("HmacSHA256");
			mac.init(new javax.crypto.spec.SecretKeySpec(segredo.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
			return java.util.Base64.getUrlEncoder()
					.withoutPadding()
					.encodeToString(mac.doFinal(texto.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
		}
		catch (java.security.GeneralSecurityException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static org.springframework.test.web.servlet.MockMvc mvcDe(ConfigurableApplicationContext ctx) {
		return org.springframework.test.web.servlet.setup.MockMvcBuilders
				.webAppContextSetup((org.springframework.web.context.WebApplicationContext) ctx)
				.build();
	}

	private static int loginDoDono(ConfigurableApplicationContext ctx, String senha) throws Exception {
		var corpo = "{\"senha\": " + new tools.jackson.databind.ObjectMapper().writeValueAsString(senha) + "}";
		return mvcDe(ctx)
				.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
						.contentType("application/json")
						.content(corpo))
				.andReturn()
				.getResponse()
				.getStatus();
	}

	private static int statusComToken(ConfigurableApplicationContext ctx, String segredo) throws Exception {
		long agora = java.time.Instant.now().getEpochSecond();
		var base64 = java.util.Base64.getUrlEncoder().withoutPadding();
		String corpo = base64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8))
				+ "." + base64.encodeToString(("{\"sub\":\"admin\",\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}")
						.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		String token = corpo + "." + hmacBase64Url(segredo, corpo);
		return mvcDe(ctx)
				.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/eu")
						.header("Authorization", "Bearer " + token))
				.andReturn()
				.getResponse()
				.getStatus();
	}

	@Test
	void ca04_12_admin_password_com_placeholder_irresoluvel_sobe_e_o_login_usa_o_valor_literal() throws Exception {
		String literal = "x${nao_existe}y-sintetica";
		try (var ctx = subir(linhaDeProducao("assistente.admin-password"), Map.of("ADMIN_PASSWORD", literal))) {
			assertThat(ctx.isRunning()).isTrue();
			assertThat(loginDoDono(ctx, literal)).isEqualTo(200);
			assertThat(loginDoDono(ctx, "xy-sintetica")).isEqualTo(401);
		}
	}

	@Test
	void ca04_12_admin_password_com_variavel_existente_nao_e_expandida() throws Exception {
		String literal = "abc${" + VAR_EXPANSIVEL + "}x";
		String expandida = "abc" + VALOR_EXPANDIDO + "x";
		try (var ctx = subir(linhaDeProducao("assistente.admin-password"), ambienteCom("ADMIN_PASSWORD", literal))) {
			assertThat(loginDoDono(ctx, literal)).isEqualTo(200);
			assertThat(loginDoDono(ctx, expandida)).isEqualTo(401);
		}
	}

	@Test
	void ca04_12_jwt_secret_com_placeholder_irresoluvel_sobe_e_o_token_do_valor_literal_vale() throws Exception {
		String literal = "segredo-${nao_existe}-sintetico-com-mais-de-32-caracteres";
		try (var ctx = subir(linhaDeProducao("assistente.jwt-secret"), Map.of("JWT_SECRET", literal))) {
			assertThat(ctx.isRunning()).isTrue();
			assertThat(statusComToken(ctx, literal)).isEqualTo(200);
		}
	}

	@Test
	void ca04_12_jwt_secret_com_variavel_existente_nao_e_expandido() throws Exception {
		String literal = "segredo-${" + VAR_EXPANSIVEL + "}-sintetico-com-mais-de-32-caracteres";
		String expandido = "segredo-" + VALOR_EXPANDIDO + "-sintetico-com-mais-de-32-caracteres";
		try (var ctx = subir(linhaDeProducao("assistente.jwt-secret"), ambienteCom("JWT_SECRET", literal))) {
			assertThat(statusComToken(ctx, literal)).isEqualTo(200);
			assertThat(statusComToken(ctx, expandido)).isEqualTo(401);
		}
	}

	@Test
	void ca04_12_webhook_secret_com_placeholder_irresoluvel_sobe_e_o_token_e_o_hmac_do_valor_literal() {
		String literal = "webhook-${nao_existe}-sintetico-com-mais-de-32-bytes";
		try (var ctx = subir(linhaDeProducao("assistente.webhook-secret"), Map.of("WEBHOOK_SECRET", literal))) {
			var webhook = ctx.getBean(br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros.class);
			assertThat(webhook.token("inst-teste")).isEqualTo(hmacBase64Url(literal, "inst-teste"));
		}
	}

	@Test
	void ca04_12_webhook_secret_com_variavel_existente_nao_e_expandido() {
		String literal = "webhook-${" + VAR_EXPANSIVEL + "}-sintetico-com-mais-de-32-bytes";
		String expandido = "webhook-" + VALOR_EXPANDIDO + "-sintetico-com-mais-de-32-bytes";
		try (var ctx = subir(linhaDeProducao("assistente.webhook-secret"), ambienteCom("WEBHOOK_SECRET", literal))) {
			var webhook = ctx.getBean(br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros.class);
			assertThat(webhook.token("inst-teste")).isEqualTo(hmacBase64Url(literal, "inst-teste"));
			assertThat(webhook.token("inst-teste")).isNotEqualTo(hmacBase64Url(expandido, "inst-teste"));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"ADMIN_PASSWORD", "JWT_SECRET", "WEBHOOK_SECRET"})
	void ca04_12_o_valor_do_segredo_com_placeholder_nunca_aparece_na_saida_nem_na_falha(String variavel,
			CapturedOutput saida) {
		// com ou sem sucesso da subida: o valor (marcador único) não vai para o log nem para a mensagem da exceção
		String marcador = "MARCADOR-QA-NAO-VAZAR";
		String valor = marcador + "-${nao_existe}-com-mais-de-32-caracteres-sinteticos";
		String chave = "assistente." + variavel.toLowerCase().replace('_', '-');
		String mensagem = "";
		try (var ctx = subir(linhaDeProducao(chave), Map.of(variavel, valor))) {
			assertThat(ctx.isRunning()).isTrue();
		}
		catch (RuntimeException erro) {
			mensagem = mensagens(erro);
		}
		assertThat(saida.getAll()).doesNotContain(marcador);
		assertThat(mensagem).doesNotContain(marcador);
	}

	// --- CA04.11: brechas do ValidadorDoCatalogo ---

	@org.springframework.web.bind.annotation.RestController
	static class RotaFalsaSemSessaoComBarraDeEscrita {
		@SemSessao
		@org.springframework.web.bind.annotation.PostMapping("/api/usuarios/")
		public Map<String, Boolean> rota() {
			return Map.of("aberta", true);
		}
	}

	@org.springframework.web.bind.annotation.RestController
	static class RotaFalsaSemSessaoComBarraDeLeitura {
		@SemSessao
		@org.springframework.web.bind.annotation.GetMapping("/api/rota-falsa-com-barra/")
		public Map<String, Boolean> rota() {
			return Map.of("aberta", true);
		}
	}

	abstract static class BaseComRotaHerdada {
		@org.springframework.web.bind.annotation.PostMapping("/api/rota-herdada")
		public Map<String, Boolean> rota() {
			return Map.of("aberta", true);
		}
	}

	@org.springframework.web.bind.annotation.RestController
	static class ControllerQueHerdaRota extends BaseComRotaHerdada {
	}

	@Test
	void ca04_11_sem_sessao_com_barra_final_que_nao_e_o_redirect_conhecido_derruba_a_subida() {
		assertThatThrownBy(() -> subir(props(), Map.of(), RotaFalsaSemSessaoComBarraDeEscrita.class))
				.satisfies(e -> assertThat(mensagens(e)).contains("POST /api/usuarios/"));
		assertThatThrownBy(() -> subir(props(), Map.of(), RotaFalsaSemSessaoComBarraDeLeitura.class))
				.satisfies(e -> assertThat(mensagens(e)).contains("GET /api/rota-falsa-com-barra/"));
	}

	@Test
	void ca04_11_o_redirect_307_real_do_logs_continua_aceito() {
		try (var ctx = subir(props(), Map.of())) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	@Test
	void ca04_11_rota_herdada_de_superclasse_fora_do_catalogo_derruba_a_subida() {
		assertThatThrownBy(() -> subir(props(), Map.of(), ControllerQueHerdaRota.class))
				.satisfies(e -> assertThat(mensagens(e)).contains("POST /api/rota-herdada"));
	}
}
