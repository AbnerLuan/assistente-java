package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA10.1, TRAVA ABSOLUTA (D15): nada sai para a Anthropic, o transcritor, a Evolution ou um serviço reais. O profile test recusa
 * subir com assistente.anthropic.url ou assistente.transcritor.url fora do loopback; as duas chaves estão no
 * application.properties e no application-test.yml, no loopback (o SemRedeTest as cobre); nenhum JID real nem host real
 * nas fixtures desta spec (spec 20: os métodos sobre o script de paridade saíram com ele).
 */
@Timeout(240)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class TravaDoCerebroTest {

	private static ConfigurableApplicationContext subir(String... propriedades) {
		var args = new ArrayList<String>(List.of("--spring.datasource.url=" + PostgresDeTeste.migrado().url(),
				"--spring.main.banner-mode=off", "--server.port=0", "--assistente.lembretes.tarefas-de-fundo=false",
				"--assistente.evolution-url=http://127.0.0.1:1"));
		args.addAll(List.of(propriedades));
		return new SpringApplicationBuilder(AssistenteApplication.class).profiles("test").web(WebApplicationType.SERVLET)
				.run(args.toArray(new String[0]));
	}

	private static void recusa(String propriedade, String valor) {
		ConfigurableApplicationContext[] contexto = new ConfigurableApplicationContext[1];
		try {
			assertThatThrownBy(() -> contexto[0] = subir("--" + propriedade + "=" + valor)).as("a subida precisa falhar com " + valor)
					.hasStackTraceContaining(propriedade);
		}
		finally {
			if (contexto[0] != null) {
				contexto[0].close();
			}
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"https://api.anthropic.com", "http://exemplo.invalid", "http://10.0.0.5:8080", "http://127.0.0.1.exemplo.invalid",
			"http://localhost@exemplo.invalid", "http://[::2]:8080"})
	void ca10_1_o_profile_test_recusa_subir_com_anthropic_url_fora_do_loopback(String url) {
		recusa("assistente.anthropic.url", url);
	}

	@ParameterizedTest
	@ValueSource(strings = {"https://transcritor.exemplo.invalid", "http://10.0.0.5:9000", "http://127.0.0.1.exemplo.invalid",
			"http://localhost@exemplo.invalid", "http://transcritor:9000"})
	void ca10_1_o_profile_test_recusa_subir_com_transcritor_url_fora_do_loopback(String url) {
		recusa("assistente.transcritor.url", url);
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1:1", "http://localhost:1"})
	void ca10_1_loopback_sobe_para_a_anthropic_e_para_o_transcritor(String url) {
		try (var contexto = subir("--assistente.anthropic.url=" + url, "--assistente.transcritor.url=" + url)) {
			assertThat(contexto.isActive()).isTrue();
			assertThat(contexto.getEnvironment().getProperty("assistente.anthropic.url")).isEqualTo(url);
			assertThat(contexto.getEnvironment().getProperty("assistente.transcritor.url")).isEqualTo(url);
		}
	}

	@Test
	void ca10_1_transcritor_url_vazia_sobe() {
		try (var contexto = subir("--assistente.transcritor.url=")) {
			assertThat(contexto.isActive()).isTrue();
		}
	}

	@Test
	void ca10_1_as_duas_urls_estao_no_loopback_no_application_properties_e_no_profile_test() throws IOException {
		var props = new java.util.Properties();
		try (var in = Files.newBufferedReader(Path.of("src/test/resources/application.properties"))) {
			props.load(in);
		}
		for (String chave : List.of("assistente.anthropic.url", "assistente.transcritor.url")) {
			String valor = props.getProperty(chave);
			assertThat(valor).as(chave + " em application.properties").isNotBlank();
			assertThat(URI.create(valor).getHost()).as(chave).isIn("127.0.0.1", "localhost");
		}
		String yml = Files.readString(Path.of("src/test/resources/application-test.yml"));
		assertThat(yml).contains("anthropic:").contains("transcritor:");
		assertThat(props.getProperty("assistente.anthropic.timeout")).isEqualTo("1s");
		// o código de produção tem a chave configurável (o SemRedeTest quebra se a URL não estiver nos dois arquivos)
		String todoOCodigo = "";
		try (Stream<Path> s = Files.walk(Path.of("src/main/java"))) {
			var fontes = new ArrayList<String>();
			for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
				fontes.add(Files.readString(p));
			}
			todoOCodigo = String.join("\n", fontes);
		}
		assertThat(todoOCodigo).contains("assistente.transcritor.url");
	}

	// --- nenhum dado real nem host real nas fixtures desta spec ---

	private static final Pattern JID_DE_PESSOA = Pattern.compile("(\\d{8,})@s\\.whatsapp\\.net");
	private static final Pattern PADRAO_SINTETICO = Pattern.compile("55000000000\\d\\d");
	private static final Pattern HOST = Pattern.compile("https?://([^/\"\\s'?#]+)");
	private static final Set<String> HOSTS_PERMITIDOS = Set.of("127.0.0.1", "localhost", "[::1]", "[::2]", "10.0.0.5", "169.254.169.254",
			"servico.exemplo.test",
			"exemplo.invalid", "transcritor.exemplo.invalid", "127.0.0.1.exemplo.invalid", "localhost@exemplo.invalid", "api.anthropic.com",
			"transcritor", "0x7f.1");

	@Test
	void ca10_1_nenhum_jid_ou_host_real_nas_fixtures_e_testes_da_spec_10() throws IOException {
		var arquivos = new ArrayList<Path>();
		for (String dir : new String[]{"src/test/java/br/com/confirmia/assistente/agentes"}) {
			try (Stream<Path> s = Files.walk(Path.of(dir))) {
				s.filter(Files::isRegularFile).forEach(arquivos::add);
			}
		}
		assertThat(arquivos).isNotEmpty();
		var fora = new ArrayList<String>();
		for (Path arquivo : arquivos) {
			String texto = Files.readString(arquivo);
			var m = JID_DE_PESSOA.matcher(texto);
			while (m.find()) {
				if (!PADRAO_SINTETICO.matcher(m.group(1)).matches()) {
					fora.add(arquivo.getFileName() + ": jid " + m.group(0));
				}
			}
			var h = HOST.matcher(texto);
			while (h.find()) {
				String host = h.group(1).replaceAll(":\\d*$", "");
				if (!HOSTS_PERMITIDOS.contains(host) && !host.startsWith("127.0.0.1")) {
					fora.add(arquivo.getFileName() + ": host " + host);
				}
			}
		}
		assertThat(fora).as("dado real ou host real em fixture").isEmpty();
	}
}
