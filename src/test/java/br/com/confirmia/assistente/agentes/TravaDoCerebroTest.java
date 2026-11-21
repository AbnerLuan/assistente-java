package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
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

/**
 * CA10.1, TRAVA ABSOLUTA (D15): nada sai para a Anthropic, o transcritor, a Evolution ou um serviço reais. O profile test recusa
 * subir com assistente.anthropic.url ou assistente.transcritor.url fora do loopback; as duas chaves estão no
 * application.properties e no application-test.yml, no loopback (o SemRedeTest as cobre); a paridade recusa URL fora das
 * dela, antes de subir qualquer lado, e nunca lê o .env; nenhum JID real nem host real nas fixtures desta spec.
 */
@Timeout(240)
class TravaDoCerebroTest {

	private static ConfigurableApplicationContext subir(String... propriedades) {
		var args = new ArrayList<String>(List.of("--spring.datasource.url=jdbc:sqlite:file:trava_cerebro?mode=memory&cache=shared",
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
	@ValueSource(strings = { "https://api.anthropic.com", "http://exemplo.invalid", "http://10.0.0.5:8080", "http://127.0.0.1.exemplo.invalid",
			"http://localhost@exemplo.invalid", "http://[::2]:8080" })
	void ca10_1_o_profile_test_recusa_subir_com_anthropic_url_fora_do_loopback(String url) {
		recusa("assistente.anthropic.url", url);
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://transcritor.exemplo.invalid", "http://10.0.0.5:9000", "http://127.0.0.1.exemplo.invalid",
			"http://localhost@exemplo.invalid", "http://transcritor:9000" })
	void ca10_1_o_profile_test_recusa_subir_com_transcritor_url_fora_do_loopback(String url) {
		recusa("assistente.transcritor.url", url);
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://127.0.0.1:1", "http://localhost:1" })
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

	// --- a paridade ---

	private static final Path SCRIPT = Path.of("scripts/paridade/paridade_cerebro.py");
	private static final Map<String, String> CERTAS = Map.of("ANTHROPIC_BASE_URL", "http://127.0.0.1:18802", "EVOLUTION_URL",
			"http://127.0.0.1:18801", "TRANSCRITOR_URL", "http://127.0.0.1:18804");

	private static Process rodar(Map<String, String> ambiente, Path cwd) throws Exception {
		var comando = new ArrayList<String>();
		comando.add(new File("C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe").exists() ? "C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe" : "python");
		comando.add(SCRIPT.toAbsolutePath().toString());
		var pb = new ProcessBuilder(comando).directory(cwd.toFile()).redirectErrorStream(true);
		for (String chave : CERTAS.keySet()) {
			pb.environment().remove(chave);
		}
		pb.environment().putAll(ambiente);
		return pb.start();
	}

	private static String saida(Process p) throws Exception {
		boolean terminou = p.waitFor(60, TimeUnit.SECONDS);
		if (!terminou) {
			p.destroyForcibly();
		}
		assertThat(terminou).as("o script precisa recusar logo, antes de subir qualquer lado").isTrue();
		return new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ANTHROPIC_BASE_URL=https://api.anthropic.com", "ANTHROPIC_BASE_URL=http://127.0.0.1:18801",
			"ANTHROPIC_BASE_URL=http://localhost:18802", "ANTHROPIC_BASE_URL=http://127.0.0.1:18802/",
			"ANTHROPIC_BASE_URL=http://127.0.0.1:18802.exemplo.invalid", "EVOLUTION_URL=http://127.0.0.1:18701",
			"EVOLUTION_URL=http://exemplo.invalid", "TRANSCRITOR_URL=http://127.0.0.1:18803", "TRANSCRITOR_URL=https://transcritor.exemplo.invalid",
			"TRANSCRITOR_URL=http://127.0.0.1:18804/transcrever" })
	void ca10_1_a_paridade_recusa_url_diferente_da_dela_antes_de_subir_qualquer_lado(String troca) throws Exception {
		assertThat(Files.exists(SCRIPT)).as("scripts/paridade/paridade_cerebro.py existe").isTrue();
		int i = troca.indexOf('=');
		var ambiente = new java.util.HashMap<>(CERTAS);
		ambiente.put(troca.substring(0, i), troca.substring(i + 1));
		var p = rodar(ambiente, Files.createTempDirectory("paridade-cerebro-cwd"));
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains(troca.substring(0, i)).contains(CERTAS.get(troca.substring(0, i)));
		assertThat(texto).doesNotContain("TOTAL DIFEREN");
	}

	@ParameterizedTest
	@ValueSource(strings = { "ANTHROPIC_BASE_URL", "EVOLUTION_URL", "TRANSCRITOR_URL" })
	void ca10_1_a_paridade_recusa_variavel_ausente_e_nunca_carrega_o_env(String ausente) throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		var cwd = Files.createTempDirectory("paridade-cerebro-env");
		// um .env sintético com os valores certos: se o script o lesse, passaria da conferência
		Files.writeString(cwd.resolve(".env"), CERTAS.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue() + "\n")
			.reduce("", String::concat));
		var ambiente = new java.util.HashMap<>(CERTAS);
		ambiente.remove(ausente);
		var p = rodar(ambiente, cwd);
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains(ausente);
		String fonte = Files.readString(SCRIPT);
		assertThat(fonte).doesNotContain("load_dotenv").doesNotContain("dotenv").doesNotContain("open(\".env").doesNotContain("memoria.db'")
			.doesNotContain("ANTHROPIC_API_KEY=sk-");
	}

	@Test
	void ca10_1_as_falsas_da_paridade_so_escutam_no_loopback_e_nas_portas_18800_a_18899() throws IOException {
		var pasta = Path.of("scripts/paridade");
		assertThat(Files.exists(pasta.resolve("anthropic_falsa.py"))).as("scripts/paridade/anthropic_falsa.py").isTrue();
		for (String nome : List.of("anthropic_falsa.py", "paridade_cerebro.py")) {
			String fonte = Files.readString(pasta.resolve(nome));
			assertThat(fonte).as(nome).contains("127.0.0.1").doesNotContain("0.0.0.0");
			var porta = Pattern.compile("127\\.0\\.0\\.1:(\\d{4,5})").matcher(fonte);
			while (porta.find()) {
				int p = Integer.parseInt(porta.group(1));
				assertThat(p).as(nome + " usa a porta " + p).isBetween(18800, 18899);
			}
		}
		assertThat(Files.readString(pasta.resolve("anthropic_falsa.py"))).contains("/v1/messages");
	}

	// --- nenhum dado real nem host real nas fixtures desta spec ---

	private static final Pattern JID_DE_PESSOA = Pattern.compile("(\\d{8,})@s\\.whatsapp\\.net");
	private static final Pattern PADRAO_SINTETICO = Pattern.compile("55000000000\\d\\d");
	private static final Pattern HOST = Pattern.compile("https?://([^/\"\\s'?#]+)");
	private static final Set<String> HOSTS_PERMITIDOS = Set.of("127.0.0.1", "localhost", "[::1]", "[::2]", "10.0.0.5", "169.254.169.254", "servico.exemplo.test",
			"exemplo.invalid", "transcritor.exemplo.invalid", "127.0.0.1.exemplo.invalid", "localhost@exemplo.invalid", "api.anthropic.com",
			"transcritor", "0x7f.1");

	@Test
	void ca10_1_nenhum_jid_ou_host_real_nas_fixtures_e_testes_da_spec_10() throws IOException {
		var arquivos = new ArrayList<Path>();
		for (String dir : new String[] { "src/test/java/br/com/confirmia/assistente/agentes" }) {
			try (Stream<Path> s = Files.walk(Path.of(dir))) {
				s.filter(Files::isRegularFile).forEach(arquivos::add);
			}
		}
		for (String extra : new String[] { "scripts/paridade/paridade_cerebro.py", "scripts/paridade/anthropic_falsa.py" }) {
			if (Files.exists(Path.of(extra))) {
				arquivos.add(Path.of(extra));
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
