package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA11a.1 e CA11a.2 (D3, D15): a subida da aplicação de verdade (SpringApplicationBuilder, banco em memória próprio, como a
 * SubidaDaAplicacaoTest da spec 02). TRAVA ABSOLUTA: o profile {@code test} recusa subir com {@code CENTRAL_URL} fora do loopback
 * (por propriedade ou pela variável de ambiente); a URL vazia é permitida; a leitura é CRUA, com strip e rstrip("/"), e a variável
 * de ambiente vale antes da propriedade. Nenhum pedido sai: só se sobe e se desliga a aplicação.
 */
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class CentralSubidaTest {

	private static final AtomicInteger SEQ = new AtomicInteger();

	static ConfigurableApplicationContext subir(Map<String, String> propriedades, Map<String, String> ambiente) {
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
		return new SpringApplicationBuilder(AssistenteApplication.class).web(WebApplicationType.SERVLET).environment(env)
				.run(args.toArray(String[]::new));
	}

	/** Sobe e desliga na hora (quando a recusa nao vem, nao deixa a aplicacao de pe). */
	private static void sobe(Map<String, String> propriedades, Map<String, String> ambiente) {
		try (var ctx = subir(propriedades, ambiente)) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	private static String mensagens(Throwable t) {
		var sb = new StringBuilder();
		for (Throwable c = t; c != null; c = c.getCause()) {
			sb.append(c.getClass().getName()).append(": ").append(c.getMessage()).append('\n');
		}
		return sb.toString();
	}

	/** O controle: a mesma subida, com a URL no loopback, funciona (para a falha dos outros testes ser pelo motivo certo). */
	@Test
	void ca11a_1_controle_profile_test_com_a_url_no_loopback_sobe() {
		try (var ctx = subir(Map.of("spring.profiles.active", "test", "assistente.central.url", "http://127.0.0.1:1"), Map.of())) {
			assertThat(ctx.isRunning()).isTrue();
			assertThat(ctx.getBean(ConfigDaCentral.class).url()).isEqualTo("http://127.0.0.1:1");
		}
	}

	@Test
	void ca11a_1_profile_test_recusa_subir_com_a_url_da_central_fora_do_loopback_por_propriedade() {
		assertThatThrownBy(() -> sobe(Map.of("spring.profiles.active", "test", "assistente.central.url", "https://central.exemplo.test"), Map.of()))
				.satisfies(e -> assertThat(mensagens(e)).containsIgnoringCase("central"));
	}

	@Test
	void ca11a_1_profile_test_recusa_subir_com_CENTRAL_URL_do_ambiente_fora_do_loopback() {
		assertThatThrownBy(() -> sobe(Map.of("spring.profiles.active", "test"), Map.of("CENTRAL_URL", "https://central.exemplo.test")))
				.satisfies(e -> assertThat(mensagens(e)).containsIgnoringCase("central"));
	}

	@Test
	void ca11a_1_profile_test_recusa_tambem_o_ip_publico_e_o_host_que_so_comeca_como_loopback() {
		for (String url : new String[]{"http://93.184.216.34:8080", "http://127.0.0.1.example.test", "http://localhost.example.test",
				"http://central.invalid"}) {
			assertThatThrownBy(() -> sobe(Map.of("spring.profiles.active", "test", "assistente.central.url", url), Map.of()))
					.as(url).satisfies(e -> assertThat(mensagens(e)).containsIgnoringCase("central"));
		}
	}

	@Test
	void ca11a_1_profile_test_permite_a_url_vazia_e_localhost() {
		try (var ctx = subir(Map.of("spring.profiles.active", "test", "assistente.central.url", ""), Map.of())) {
			assertThat(ctx.getBean(ConfigDaCentral.class).url()).isEmpty();
			assertThat(ctx.getBean(ConfigDaCentral.class).configurada()).isFalse();
		}
		try (var ctx = subir(Map.of("spring.profiles.active", "test", "assistente.central.url", "http://localhost:1"), Map.of())) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	@Test
	void ca11a_1_a_mensagem_da_recusa_nao_leva_o_valor_do_token() {
		String token = "tok-sintetico-nao-pode-vazar-0001";
		assertThatThrownBy(() -> sobe(Map.of("spring.profiles.active", "test", "assistente.central.url", "https://central.exemplo.test",
				"assistente.central-token", token), Map.of())).satisfies(e -> assertThat(mensagens(e)).doesNotContain(token));
	}

	// port: test_variaveis_so_espaco_contam_como_vazias, D3 (leitura crua)
	@Test
	void ca11a_2_variaveis_de_ambiente_lidas_cruas_com_strip_e_rstrip_da_url_e_valendo_antes_da_propriedade() {
		var ambiente = Map.of("CENTRAL_URL", "  http://127.0.0.1:1///  ", "CENTRAL_TOKEN", "  tok-${NAO_EXISTE}-xyz-sintetico  ", "CENTRAL_NUMERO",
				"  +55 11 97507-0239\t");
		try (var ctx = subir(Map.of("assistente.central.url", "http://127.0.0.1:2", "assistente.central-token", "da-propriedade",
				"assistente.central.numero", "5500000000000"), ambiente)) {
			var config = ctx.getBean(ConfigDaCentral.class);
			assertThat(config.url()).isEqualTo("http://127.0.0.1:1");
			assertThat(config.token()).isEqualTo("tok-${NAO_EXISTE}-xyz-sintetico");
			assertThat(config.numero()).isEqualTo("+55 11 97507-0239");
			assertThat(config.configurada()).isTrue();
		}
	}

	@Test
	void ca11a_2_variaveis_so_de_espaco_valem_como_vazias_e_a_central_nao_esta_configurada() {
		var ambiente = Map.of("CENTRAL_URL", "   ", "CENTRAL_TOKEN", " \t ", "CENTRAL_NUMERO", "  ");
		try (var ctx = subir(Map.of(), ambiente)) {
			var config = ctx.getBean(ConfigDaCentral.class);
			assertThat(config.url()).isEmpty();
			assertThat(config.token()).isEmpty();
			assertThat(config.numero()).isEmpty();
			assertThat(config.configurada()).isFalse();
		}
	}

	@Test
	void ca11a_2_a_url_so_com_barras_vira_vazia() {
		try (var ctx = subir(Map.of(), Map.of("CENTRAL_URL", "///", "CENTRAL_TOKEN", "tok-sintetico-0001"))) {
			assertThat(ctx.getBean(ConfigDaCentral.class).url()).isEmpty();
			assertThat(ctx.getBean(ConfigDaCentral.class).configurada()).isFalse();
		}
	}

	@Test
	void ca11a_2_o_timeout_e_a_propriedade_em_segundos_e_o_do_ambiente_de_teste_e_1_s() {
		try (var ctx = subir(Map.of("spring.profiles.active", "test"), Map.of())) {
			assertThat(ctx.getBean(ConfigDaCentral.class).timeout()).isEqualTo(java.time.Duration.ofSeconds(1));
		}
	}

	@Test
	void ca11a_2_o_bean_da_central_do_pessoal_e_o_FerramentasDaCentral_e_o_primario() {
		try (var ctx = subir(Map.of(), Map.of())) {
			var central = ctx.getBean(br.com.confirmia.assistente.agentes.CentralDoCerebro.class);
			assertThat(central.getClass().getName()).isEqualTo("br.com.confirmia.assistente.central.FerramentasDaCentral");
		}
	}
}
