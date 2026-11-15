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
 * Testes nunca falam com a rede: toda URL externa configurável ({@code ${...-url:...}} no código) precisa
 * apontar para o loopback no profile de teste. URL nova sem entrada em application-test.yml quebra aqui.
 */
class SemRedeTest extends TesteDeIntegracao {

	private static final Pattern URL_CONFIGURAVEL = Pattern.compile("\\$\\{([\\w.-]+-url):");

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
