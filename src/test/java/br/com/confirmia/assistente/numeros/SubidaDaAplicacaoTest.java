package br.com.confirmia.assistente.numeros;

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
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * A subida que falha (CA02.5 e CA02.14): perfil desconhecido, EVOLUTION_INSTANCE do outro perfil, CENTRAL_* no
 * ATENDIMENTO e WEBHOOK_SECRET curto ou ausente derrubam a subida, com a aplicação de verdade (SpringApplicationBuilder,
 * com um banco em memória próprio). As propriedades vão como argumentos de linha de comando (precedência máxima); as
 * variáveis de ambiente CENTRAL_* entram pelo systemEnvironment do Environment (a JVM dos testes não tem como setar
 * variáveis reais), então a produção precisa lê-las pelo Environment.
 */
@ExtendWith(OutputCaptureExtension.class)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class SubidaDaAplicacaoTest {

	private static final AtomicInteger SEQ = new AtomicInteger();

	/** Sobe a aplicação inteira com as propriedades dadas (sobre as do application.properties de teste). */
	static ConfigurableApplicationContext subir(Map<String, String> propriedades, Map<String, String> ambiente) {
		var args = new ArrayList<String>();
		if (!propriedades.containsKey("spring.datasource.url")) {
			args.add("--spring.datasource.url=" + PostgresDeTeste.migrado().url());
		}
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
		return new SpringApplicationBuilder(AssistenteApplication.class).web(WebApplicationType.SERVLET)
				.environment(env)
				.run(args.toArray(String[]::new));
	}

	static ConfigurableApplicationContext subir(Map<String, String> propriedades) {
		return subir(propriedades, Map.of());
	}

	private static Map<String, String> props(String... pares) {
		var m = new LinkedHashMap<String, String>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put(pares[i], pares[i + 1]);
		}
		return m;
	}

	/** As mensagens de toda a cadeia de causas. */
	private static String mensagens(Throwable t) {
		var sb = new StringBuilder();
		for (Throwable c = t; c != null; c = c.getCause()) {
			sb.append(c.getClass().getName()).append(": ").append(c.getMessage()).append('\n');
		}
		return sb.toString();
	}

	private static void sobe(Map<String, String> propriedades, Map<String, String> ambiente) {
		try (var ctx = subir(propriedades, ambiente)) {
			assertThat(ctx.isRunning()).isTrue();
		}
	}

	// --- CA02.5: perfil ---

	@Test
	void ca02_5_perfil_padrao_pessoal_e_atendimento_com_a_instancia_certa_sobem() {
		sobe(props("assistente.perfil", "PESSOAL"), Map.of());
		sobe(props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance", "atend-teste"), Map.of());
	}

	/**
	 * A linha assistente.perfil do application.properties de PRODUÇÃO (o de teste a substitui no classpath). O teste a
	 * passa como argumento de linha de comando, então o placeholder dela ({@code ${PERFIL:...}}) resolve contra o
	 * systemEnvironment injetado: é o caminho de produção, variável de ambiente ausente ou vazia. Sem a linha (se a
	 * produção passar a ler a variável direto), não passa nada e vale só o ambiente.
	 */
	private static Map<String, String> perfilDeProducao() {
		try {
			for (String linha : java.nio.file.Files.readAllLines(java.nio.file.Path.of("src/main/resources/application.properties"))) {
				if (linha.startsWith("assistente.perfil=")) {
					return props("assistente.perfil", linha.substring("assistente.perfil=".length()));
				}
			}
			return new LinkedHashMap<>();
		}
		catch (java.io.IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
	}

	@Test
	void ca02_5_variavel_perfil_ausente_vale_pessoal_pelo_caminho_de_producao() {
		sobe(perfilDeProducao(), Map.of());
		// port: perfil.ler: variável ausente vale PESSOAL
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "  ", "\t"})
	void ca02_5_variavel_perfil_vazia_ou_em_branco_derruba_a_subida_pela_producao_como_o_python(String valor) {
		// Python: PERFIL="" ou "  " (existe) vira "" no strip, fora de PERFIS: ErroPerfil "PERFIL='...' desconhecido"
		assertThatThrownBy(() -> subir(perfilDeProducao(), Map.of("PERFIL", valor))).satisfies(e -> {
			assertThat(mensagens(e)).contains("PERFIL=").containsIgnoringCase("desconhecido");
		});
	}

	@Test
	void ca02_5_variavel_perfil_atendimento_pelo_caminho_de_producao_sobe() {
		sobe(perfilDeProducao().isEmpty() ? props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance",
				"atend-teste") : concat(perfilDeProducao(), props("assistente.evolution-instance", "atend-teste")),
				Map.of("PERFIL", " ATENDIMENTO "));
	}

	private static Map<String, String> concat(Map<String, String> a, Map<String, String> b) {
		var m = new LinkedHashMap<>(a);
		m.putAll(b);
		return m;
	}

	@ParameterizedTest
	@ValueSource(strings = {"XPTO", "pessoal", "atendimento", "Pessoal", "PESSOAL;ATENDIMENTO"})
	void ca02_5_perfil_desconhecido_derruba_a_subida(String perfil) {
		assertThatThrownBy(() -> subir(props("assistente.perfil", perfil)))
				.satisfies(e -> assertThat(mensagens(e)).containsIgnoringCase("perfil"));
	}

	@Test
	void ca02_5_atendimento_com_a_evolution_instance_do_pessoal_derruba_a_subida() {
		assertThatThrownBy(() -> subir(props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance", "teste")))
				.satisfies(e -> assertThat(mensagens(e)).containsIgnoringCase("instance").contains("teste"));
	}

	@Test
	void ca02_5_pessoal_com_a_evolution_instance_do_atendimento_derruba_a_subida() {
		assertThatThrownBy(() -> subir(props("assistente.perfil", "PESSOAL", "assistente.evolution-instance", "atend-x")))
				.satisfies(e -> assertThat(mensagens(e)).containsIgnoringCase("instance").contains("atend-x"));
	}

	@Test
	void ca02_5_evolution_instance_vazia_passa_nos_dois_perfis() {
		sobe(props("assistente.perfil", "PESSOAL", "assistente.evolution-instance", ""), Map.of());
		sobe(props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance", ""), Map.of());
	}

	@ParameterizedTest
	@ValueSource(strings = {"CENTRAL_TOKEN", "CENTRAL_URL", "central_numero", "CENTRAL_"})
	void ca02_5_variavel_central_no_ambiente_do_atendimento_derruba_a_subida_e_so_o_nome_vai_na_mensagem(String nome) {
		String valor = "valor-secreto-da-central-0001";
		assertThatThrownBy(() -> subir(props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance",
				"atend-teste"), Map.of(nome, valor)))
				.satisfies(e -> {
					assertThat(mensagens(e)).containsIgnoringCase(nome);
					assertThat(mensagens(e)).doesNotContain(valor);
				});
	}

	@Test
	void ca02_5_variavel_central_vazia_tambem_derruba_o_atendimento() {
		assertThatThrownBy(() -> subir(props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance",
				"atend-teste"), Map.of("CENTRAL_TOKEN", ""))).isInstanceOf(Exception.class);
	}

	@Test
	void ca02_5_central_no_pessoal_e_nomes_parecidos_no_atendimento_nao_atrapalham() {
		sobe(props("assistente.perfil", "PESSOAL"), Map.of("CENTRAL_TOKEN", "x", "CENTRAL_URL", "y"));
		sobe(props("assistente.perfil", "ATENDIMENTO", "assistente.evolution-instance", "atend-teste"),
				Map.of("CENTRALIZADO", "x", "XCENTRAL_A", "y", "MINHA_CENTRAL_B", "z"));
	}

	// --- CA02.14: WEBHOOK_SECRET ---

	@ParameterizedTest
	@ValueSource(strings = {"", "Qz9#kW", "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx", "ééééééééééééééx"})
	void ca02_14_webhook_secret_ausente_ou_curto_derruba_a_subida_sem_vazar_o_valor(String segredo, CapturedOutput saida) {
		// "" = ausente; segredo curto com valor que não aparece por acaso em nome de classe ou log (um "x" sozinho
		// aparece em "Exception"); 31 bytes de ASCII; 15 'é' + 'x' = 31 bytes em UTF-8 (o mínimo é de 32 bytes)
		assertThatThrownBy(() -> subir(props("assistente.webhook-secret", segredo))).satisfies(e -> {
			assertThat(mensagens(e)).contains("WEBHOOK_SECRET");
			if (!segredo.isEmpty()) {
				assertThat(mensagens(e)).doesNotContain(segredo);
			}
		});
		if (!segredo.isEmpty()) {
			assertThat(saida.getAll()).doesNotContain(segredo);
		}
		// port: test_ca02_10_subida_sem_segredo_forte_falha
	}

	@ParameterizedTest
	@ValueSource(strings = {"xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx", "éééééééééééééééé"})
	void ca02_14_webhook_secret_de_32_bytes_sobe(String segredo) {
		sobe(props("assistente.webhook-secret", segredo), Map.of());
		// port: test_ca02_10_segredo_de_32_bytes_sobe
	}
}
