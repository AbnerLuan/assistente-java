package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import br.com.confirmia.assistente.AssistenteApplication;

/**
 * CA16.1, TRAVA ABSOLUTA (D4): o envio em massa e o pior caso de WhatsApp indevido (um lote de 500 telefones). Sem Spring (a subida e
 * montada a mao, como no TravaAbsolutaTest da 08): a subida recusada com a Evolution fora do loopback, nas duas variacoes de
 * {@code tarefas-de-fundo}; a mensagem exata da trava do trabalhador, sem o valor da URL; a paridade que recusa antes de subir qualquer
 * lado; e a varredura de telefones fora do padrao sintetico em fixture, teste e script.
 *
 * <p>
 * Obs. para a implementacao: a trava do canal (08, Canais) tambem derruba a subida com a URL fora do loopback e pode vir antes da do
 * trabalhador; por isso a mensagem EXATA da D4 e conferida na unidade estatica {@code TrabalhadorDoEnvioEmMassa.conferirTrava}, e o
 * contexto so exige que a subida falhe citando {@code assistente.evolution-url} e sem o valor da URL.
 */
@Timeout(180)
class TravaAbsolutaDoEnvioTest {

	private static final String MENSAGEM_D4 = "Envio em massa: assistente.evolution-url fora do loopback com assistente.sem-rede=true; a subida foi recusada";
	private static final String URL_PROIBIDA = "https://evolution.exemplo.invalid";

	private static ConfigurableApplicationContext subir(String url, boolean tarefasDeFundo) {
		return new SpringApplicationBuilder(AssistenteApplication.class).profiles("test").web(WebApplicationType.SERVLET)
			.run("--assistente.perfil=ATENDIMENTO", "--assistente.evolution-url=" + url,
					"--spring.datasource.url=jdbc:sqlite:file:trava_envio_massa?mode=memory&cache=shared", "--spring.main.banner-mode=off",
					"--server.port=0", "--assistente.lembretes.tarefas-de-fundo=false",
					"--assistente.atendimento.tarefas-de-fundo=" + tarefasDeFundo);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void ca16_1_o_contexto_atendimento_com_a_evolution_fora_do_loopback_nao_sobe_nem_com_o_laco_ligado(boolean tarefasDeFundo) {
		ConfigurableApplicationContext[] contexto = new ConfigurableApplicationContext[1];
		try {
			assertThatThrownBy(() -> contexto[0] = subir(URL_PROIBIDA, tarefasDeFundo)).as("a subida precisa falhar")
				.hasStackTraceContaining("assistente.evolution-url").satisfies(erro -> {
					var pilha = new StringBuilder();
					for (Throwable t = erro; t != null; t = t.getCause()) {
						pilha.append(t.getMessage()).append('\n');
					}
					assertThat(pilha.toString()).as("a mensagem nunca traz o valor da URL").doesNotContain("evolution.exemplo.invalid");
				});
		}
		finally {
			if (contexto[0] != null) {
				contexto[0].close();
			}
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://exemplo.invalid", "https://evolution.exemplo.invalid", "http://10.0.0.5:8080", "http://127.0.0.1.exemplo.invalid",
			"http://localhost@exemplo.invalid", "http://[::2]:8080", "" })
	void ca16_1_a_trava_do_trabalhador_recusa_url_fora_do_loopback_com_sem_rede_com_a_mensagem_da_d4(String url) {
		assertThatThrownBy(() -> TrabalhadorDoEnvioEmMassa.conferirTrava(url, true)).isInstanceOf(IllegalStateException.class)
			.hasMessage(MENSAGEM_D4).satisfies(e -> {
				if (!url.isEmpty()) {
					assertThat(e.getMessage()).doesNotContain(url);
				}
			});
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://127.0.0.1:1", "http://localhost:19601", "http://127.0.0.1:19601/" })
	void ca16_1_loopback_passa_e_sem_a_chave_sem_rede_qualquer_url_passa(String url) {
		assertThatCode(() -> TrabalhadorDoEnvioEmMassa.conferirTrava(url, true)).doesNotThrowAnyException();
		assertThatCode(() -> TrabalhadorDoEnvioEmMassa.conferirTrava("https://evolution.exemplo.invalid", false)).doesNotThrowAnyException();
	}

	// --- a paridade recusa antes de subir qualquer lado ---

	private static final Path SCRIPT = Path.of("scripts/paridade/paridade_envio_massa.py");

	private static Process rodar(String evolutionUrl, Path cwd) throws Exception {
		var comando = new ArrayList<String>();
		comando.add(new File("C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe").exists() ? "C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe"
				: "python");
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
	@ValueSource(strings = { "http://exemplo.invalid", "http://127.0.0.1:19602", "http://localhost:19601", "https://127.0.0.1:19601",
			"http://127.0.0.1:19601/", "http://127.0.0.1:19601.exemplo.invalid" })
	void ca16_1_a_paridade_recusa_evolution_url_diferente_do_endereco_da_falsa(String url) throws Exception {
		assertThat(Files.exists(SCRIPT)).as("scripts/paridade/paridade_envio_massa.py existe").isTrue();
		var p = rodar(url, Files.createTempDirectory("paridade-envio-cwd"));
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains("EVOLUTION_URL").contains("http://127.0.0.1:19601");
		assertThat(texto).doesNotContain("TOTAL DIFEREN");
	}

	@Test
	void ca16_1_a_paridade_nunca_carrega_o_env_nem_usa_memoria_db_nem_telefone_fora_do_seed() throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		var cwd = Files.createTempDirectory("paridade-envio-env");
		Files.writeString(cwd.resolve(".env"), "EVOLUTION_URL=http://127.0.0.1:19601\n");
		var p = rodar(null, cwd);
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		String fonte = Files.readString(SCRIPT);
		assertThat(fonte).doesNotContain("load_dotenv").doesNotContain("dotenv").doesNotContain("read_text(").doesNotContain("open(\".env");
		assertThat(fonte).contains("19601").contains("19602").contains("19603").contains("19610").contains("19620");
		assertThat(fonte).contains("ANTHROPIC_BASE_URL").contains("memoria.db").contains("sendText");
		String falsa = Files.readString(Path.of("scripts/paridade/evolution_falsa.py"));
		assertThat(falsa).contains("127.0.0.1").doesNotContain("0.0.0.0").contains("whatsappNumbers");
	}

	// --- varredura de telefones ---

	private static final Pattern TELEFONE_NO_TEXTO = Pattern.compile("(?<![0-9A-Za-z])55[0-9]{10,11}(?![0-9])");
	private static final Pattern PADRAO_SINTETICO = Pattern.compile("55119000000[0-9]{2}|5542911110000|5542922220000|5531[0-9]{8,9}|5541987654321|"
			+ "5511987654321|551134567890|551123456789|551154321000|551145678901|5511999990000|5500000000[0-9]{3}");

	@Test
	void ca16_1_nenhum_telefone_fora_do_padrao_sintetico_em_fixture_teste_ou_script() throws Exception {
		var arquivos = new ArrayList<Path>();
		try (var pasta = Files.list(Path.of("src/test/java/br/com/confirmia/assistente/atendimento/envios"))) {
			pasta.filter(a -> a.toString().endsWith(".java")).forEach(arquivos::add);
		}
		for (String extra : List.of("scripts/paridade/paridade_envio_massa.py", "scripts/paridade/evolution_falsa.py")) {
			if (Files.exists(Path.of(extra))) {
				arquivos.add(Path.of(extra));
			}
		}
		for (Path arquivo : arquivos) {
			var m = TELEFONE_NO_TEXTO.matcher(Files.readString(arquivo));
			while (m.find()) {
				assertThat(m.group()).as(arquivo.getFileName() + ": telefone fora do padrao sintetico").matches(PADRAO_SINTETICO);
			}
		}
	}
}
