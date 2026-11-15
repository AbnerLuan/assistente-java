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

/**
 * CA04.12 (D3): sem ADMIN_PASSWORD a aplicação não sobe e a mensagem não leva valor algum (mesmo estilo de subida de
 * numeros/SubidaDaAplicacaoTest); e CA04.11 (a subida falha se uma rota /api/** do Java está fora do catálogo).
 * Portado de test_api.py::test_configuracao_incompleta_503 (aqui vira falha de subida) e
 * test_spec13_permissoes.py::test_ca13_1_*.
 */
@ExtendWith(OutputCaptureExtension.class)
class ConfiguracaoDaSubidaTest {

	private static final AtomicInteger SEQ = new AtomicInteger();
	private static final String JWT_FORTE = "segredo-sintetico-dos-testes-com-mais-de-32-caracteres";

	static ConfigurableApplicationContext subir(Map<String, String> propriedades, Map<String, String> ambiente,
			Class<?>... extras) {
		var args = new ArrayList<String>();
		args.add("--spring.datasource.url=jdbc:sqlite:file:subida04" + SEQ.incrementAndGet() + "?mode=memory&cache=shared");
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
	@ValueSource(strings = { "", " ", "   ", "\t" })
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
}
