package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * CA08.1, TRAVA ABSOLUTA (D16): nenhum envio real de WhatsApp. O canal no profile test recusa subir com a URL da Evolution fora
 * do loopback (falha a subida, não o envio); nenhum JID fora do padrão sintético em fixture ou teste (spec 20: os métodos
 * sobre o script de paridade saíram com ele). O SemRedeTest continua exigindo o loopback.
 */
@Timeout(180)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class TravaAbsolutaTest {

	/** Os argumentos de linha de comando têm a maior precedência: valem sobre application.properties e application-test.yml. */
	private static ConfigurableApplicationContext subir(String urlDaEvolution) {
		return new SpringApplicationBuilder(AssistenteApplication.class).profiles("test")
				.web(WebApplicationType.SERVLET)
				.run("--assistente.evolution-url=" + urlDaEvolution,
						"--spring.datasource.url=" + PostgresDeTeste.migrado().url(),
						"--spring.main.banner-mode=off", "--server.port=0", "--assistente.lembretes.tarefas-de-fundo=false");
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://exemplo.invalid", "https://evolution.example.com", "http://10.0.0.5:8080",
			"http://127.0.0.1.exemplo.invalid", "http://localhost@exemplo.invalid", "http://[::2]:8080", ""})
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
	@ValueSource(strings = {"http://127.0.0.1:1", "http://localhost:1"})
	void ca08_1_loopback_sobe(String url) {
		try (var contexto = subir(url)) {
			assertThat(contexto.isActive()).isTrue();
			assertThat(contexto.getEnvironment().getProperty("assistente.evolution-url")).isEqualTo(url);
		}
	}

	private static final Pattern JID_DE_PESSOA = Pattern.compile("(\\d{8,})@s\\.whatsapp\\.net");
	private static final Pattern PADRAO_SINTETICO = Pattern.compile("55000000000\\d\\d");

	@Test
	void ca08_1_nenhum_jid_fora_do_padrao_sintetico_em_fixture_ou_teste_da_spec_08() throws Exception {
		var fora = new ArrayList<String>();
		var arquivos = new ArrayList<Path>();
		for (String dir : new String[]{"src/test/java/br/com/confirmia/assistente/canal"}) {
			try (Stream<Path> s = Files.walk(Path.of(dir))) {
				s.filter(Files::isRegularFile).forEach(arquivos::add);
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
