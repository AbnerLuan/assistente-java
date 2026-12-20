package br.com.confirmia.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

/**
 * Testes nunca falam com a rede: toda URL externa configurável ({@code ${...-url:...}} ou {@code ${...anthropic.url:...}} no código) precisa
 * apontar para o loopback no profile de teste. URL nova sem entrada em application-test.yml quebra aqui.
 */
class SemRedeTest extends TesteDeIntegracao {

	private static final Pattern URL_CONFIGURAVEL = Pattern.compile("\\$\\{([\\w.-]+[-.]url):");

	@Autowired
	private Environment env;

	@Test
	void todaUrlExternaDoCodigo_apontaParaLoopbackNosTestes() throws IOException {
		for (String chave : urlsConfiguraveis()) {
			String valor = env.getProperty(chave);
			assertThat(valor).as("%s precisa estar em application-test.yml", chave).isNotBlank();
			assertThat(URI.create(valor).getHost()).as(chave).isIn("127.0.0.1", "localhost");
		}
	}

	/** Spec 05 (D2/D5): a URL da Anthropic fica no loopback e o diretório dos guias nunca é o docs/ real. */
	@Test
	void ca05_anthropic_no_loopback_e_docs_dir_de_teste() {
		assertThat(URI.create(env.getProperty("assistente.anthropic.url", "")).getHost()).isIn("127.0.0.1", "localhost");
		assertThat(env.getProperty("assistente.docs.dir", "")).isNotBlank().isNotEqualTo("docs");
	}

	/**
	 * As classes que herdam de TesteBase não ativam o profile test: valem só as chaves de src/test/resources/application.properties.
	 * Toda URL externa configurável precisa estar lá também, no loopback (achado do revisor da spec 06).
	 */
	@Test
	void todaUrlExternaDoCodigo_apontaParaLoopbackTambemSemOProfileTest() throws IOException {
		var props = new java.util.Properties();
		try (var in = Files.newBufferedReader(Path.of("src/test/resources/application.properties"))) {
			props.load(in);
		}
		for (String chave : urlsConfiguraveis()) {
			String valor = props.getProperty(chave);
			assertThat(valor).as("%s precisa estar em src/test/resources/application.properties", chave).isNotBlank();
			assertThat(URI.create(valor).getHost()).as(chave).isIn("127.0.0.1", "localhost");
		}
		assertThat(props.getProperty("assistente.docs.dir", "")).isNotBlank().isNotEqualTo("docs");
	}

	/** Spec 07 (D9/D10): o healthchecks no loopback e as tarefas de fundo desligadas, com ou sem o profile test. */
	@Test
	void ca07_hc_numeros_no_loopback_e_tarefas_de_fundo_desligadas_nos_testes() throws IOException {
		assertThat(URI.create(env.getProperty("assistente.hc-numeros-url", "")).getHost()).isIn("127.0.0.1", "localhost");
		assertThat(env.getProperty("assistente.numeros.tarefas-de-fundo")).isEqualTo("false");
		var props = new java.util.Properties();
		try (var in = Files.newBufferedReader(Path.of("src/test/resources/application.properties"))) {
			props.load(in);
		}
		assertThat(URI.create(props.getProperty("assistente.hc-numeros-url", "")).getHost()).isIn("127.0.0.1", "localhost");
		assertThat(props.getProperty("assistente.numeros.tarefas-de-fundo")).isEqualTo("false");
	}

	/** Spec 11a (D3, D15, CA11a.1): a Central no loopback, com token sintetico e timeout curto, com ou sem o profile test. */
	@Test
	void ca11a_1_central_url_no_loopback_com_token_sintetico_e_timeout_curto_nos_testes() throws IOException {
		assertThat(URI.create(env.getProperty("assistente.central.url", "")).getHost()).isIn("127.0.0.1", "localhost");
		assertThat(env.getProperty("assistente.central-token")).isEqualTo("tok-sintetico-central-0001");
		assertThat(env.getProperty("assistente.central.timeout")).isEqualTo("1s");
		var props = new java.util.Properties();
		try (var in = Files.newBufferedReader(Path.of("src/test/resources/application.properties"))) {
			props.load(in);
		}
		assertThat(URI.create(props.getProperty("assistente.central.url", "")).getHost()).isIn("127.0.0.1", "localhost");
		assertThat(props.getProperty("assistente.central-token")).isEqualTo("tok-sintetico-central-0001");
	}

	/** Spec META (lote 1, CAMETA.15): a Graph API da Meta no loopback, com ou sem o profile test (o catálogo genérico acima também a pega pelo graph-url). */
	@Test
	void cameta15_graph_url_da_meta_no_loopback_nos_testes() throws IOException {
		assertThat(URI.create(env.getProperty("assistente.meta.graph-url", "")).getHost()).isIn("127.0.0.1", "localhost");
		var props = new java.util.Properties();
		try (var in = Files.newBufferedReader(Path.of("src/test/resources/application.properties"))) {
			props.load(in);
		}
		assertThat(URI.create(props.getProperty("assistente.meta.graph-url", "")).getHost()).isIn("127.0.0.1", "localhost");
		assertThat(urlsConfiguraveis()).contains("assistente.meta.graph-url");
	}

	private static Set<String> urlsConfiguraveis() throws IOException {
		Set<String> chaves = new TreeSet<>();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java"))) {
			for (Path arquivo : arquivos.filter(p -> p.toString().endsWith(".java")).toList()) {
				URL_CONFIGURAVEL.matcher(Files.readString(arquivo)).results().forEach(m -> chaves.add(m.group(1)));
			}
		}
		return chaves;
	}

}
