package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * CA08.1, TRAVA ABSOLUTA (D16): nenhum envio real de WhatsApp. O canal no profile test recusa subir com a URL da Evolution fora
 * do loopback (falha a subida, não o envio); a paridade recusa EVOLUTION_URL diferente de http://127.0.0.1:18701 e nunca lê
 * .env; nenhum JID fora do padrão sintético em fixture, teste ou script. O SemRedeTest continua exigindo o loopback.
 */
@Timeout(180)
class TravaAbsolutaTest {

	/** Os argumentos de linha de comando têm a maior precedência: valem sobre application.properties e application-test.yml. */
	private static ConfigurableApplicationContext subir(String urlDaEvolution) {
		return new SpringApplicationBuilder(AssistenteApplication.class).profiles("test")
			.web(WebApplicationType.SERVLET)
			.run("--assistente.evolution-url=" + urlDaEvolution,
					"--spring.datasource.url=jdbc:sqlite:file:trava_absoluta?mode=memory&cache=shared",
					"--spring.main.banner-mode=off", "--server.port=0", "--assistente.lembretes.tarefas-de-fundo=false");
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://exemplo.invalid", "https://evolution.example.com", "http://10.0.0.5:8080",
			"http://127.0.0.1.exemplo.invalid", "http://localhost@exemplo.invalid", "http://[::2]:8080", "" })
	void ca08_1_o_canal_no_profile_test_recusa_subir_com_url_fora_do_loopback(String url) {
		ConfigurableApplicationContext[] contexto = new ConfigurableApplicationContext[1];
		try {
			assertThatThrownBy(() -> contexto[0] = subir(url)).as("a subida precisa falhar com " + url)
				.hasStackTraceContaining("assistente.evolution-url");
		}
		finally {
			if (contexto[0] != null) {
				contexto[0].close();
			}
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://127.0.0.1:1", "http://localhost:1" })
	void ca08_1_loopback_sobe(String url) {
		try (var contexto = subir(url)) {
			assertThat(contexto.isActive()).isTrue();
			assertThat(contexto.getEnvironment().getProperty("assistente.evolution-url")).isEqualTo(url);
		}
	}

	private static final Path SCRIPT = Path.of("scripts/paridade/paridade_envio.py");

	private static Process rodar(String evolutionUrl, Path cwd) throws Exception {
		var comando = new ArrayList<String>();
		comando.add(new File("C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe").exists() ? "C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe" : "python");
		comando.add(SCRIPT.toAbsolutePath().toString());
		var pb = new ProcessBuilder(comando).directory(cwd.toFile()).redirectErrorStream(true);
		pb.environment().remove("EVOLUTION_URL");
		if (evolutionUrl != null) {
			pb.environment().put("EVOLUTION_URL", evolutionUrl);
		}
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
	@ValueSource(strings = { "http://exemplo.invalid", "http://127.0.0.1:18702", "http://localhost:18701", "https://127.0.0.1:18701",
			"http://127.0.0.1:18701/", "http://127.0.0.1:18701.exemplo.invalid" })
	void ca08_1_a_paridade_recusa_evolution_url_diferente_do_endereco_da_falsa(String url) throws Exception {
		assertThat(Files.exists(SCRIPT)).as("scripts/paridade/paridade_envio.py existe").isTrue();
		var p = rodar(url, Files.createTempDirectory("paridade-cwd"));
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains("EVOLUTION_URL").contains("http://127.0.0.1:18701");
		assertThat(texto).doesNotContain("TOTAL DIFEREN");
	}

	@Test
	void ca08_1_a_paridade_nunca_carrega_o_env() throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		var cwd = Files.createTempDirectory("paridade-env");
		// um .env sintético com o endereço certo: se o script o lesse, passaria da conferência
		Files.writeString(cwd.resolve(".env"), "EVOLUTION_URL=http://127.0.0.1:18701\n");
		var p = rodar(null, cwd);
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains("EVOLUTION_URL");
		String fonte = Files.readString(SCRIPT);
		assertThat(fonte).doesNotContain("load_dotenv").doesNotContain("dotenv").doesNotContain("read_text(") .doesNotContain("open(\".env");
	}

	@Test
	void ca08_1_a_falsa_do_script_so_escuta_no_loopback() throws Exception {
		String falsa = Files.readString(Path.of("scripts/paridade/evolution_falsa.py"));
		assertThat(falsa).contains("127.0.0.1").doesNotContain("0.0.0.0").contains("sendText");
	}

	private static final Pattern JID_DE_PESSOA = Pattern.compile("(\\d{8,})@s\\.whatsapp\\.net");
	private static final Pattern PADRAO_SINTETICO = Pattern.compile("55000000000\\d\\d");

	@Test
	void ca08_1_nenhum_jid_fora_do_padrao_sintetico_em_fixture_teste_ou_script_da_spec_08() throws Exception {
		var fora = new ArrayList<String>();
		var arquivos = new ArrayList<Path>();
		for (String dir : new String[] { "src/test/java/br/com/confirmia/assistente/canal" }) {
			try (Stream<Path> s = Files.walk(Path.of(dir))) {
				s.filter(Files::isRegularFile).forEach(arquivos::add);
			}
		}
		for (String script : new String[] { "scripts/paridade/paridade_envio.py", "scripts/paridade/evolution_falsa.py" }) {
			if (Files.exists(Path.of(script))) {
				arquivos.add(Path.of(script));
			}
		}
		assertThat(arquivos).isNotEmpty();
		for (Path arquivo : arquivos) {
			var m = JID_DE_PESSOA.matcher(Files.readString(arquivo));
			while (m.find()) {
				if (!PADRAO_SINTETICO.matcher(m.group(1)).matches()) {
					fora.add(arquivo.getFileName() + ": " + m.group());
				}
			}
		}
		assertThat(fora).as("JIDs fora de 55000000000NN").isEmpty();
	}

	@Test
	void ca08_1_a_evolution_falsa_dos_testes_so_aceita_conexao_do_loopback() {
		var falsa = br.com.confirmia.assistente.numeros.EvolutionFalsa.compartilhada();
		assertThat(falsa.url()).startsWith("http://127.0.0.1:");
	}
}
