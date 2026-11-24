package br.com.confirmia.assistente.base.teste;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * O {@code src/main/resources/application.properties} lido do disco. O {@code application.properties} de {@code src/test/resources}
 * o esconde no classpath dos testes, entao quem quer conferir (ou aplicar) uma chave da producao le por aqui.
 */
public final class PropriedadesDoMain {

	private static final Properties PROPS = carregar();

	private PropriedadesDoMain() {
	}

	private static Properties carregar() {
		var p = new Properties();
		try (Reader r = Files.newBufferedReader(Path.of("src/main/resources/application.properties"), StandardCharsets.UTF_8)) {
			p.load(r);
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
		return p;
	}

	/** O valor cru (sem resolver ${...}); null se a chave nao esta no arquivo. */
	public static String ler(String chave) {
		return PROPS.getProperty(chave);
	}

	public static java.util.Set<String> chaves() {
		return PROPS.stringPropertyNames();
	}
}
