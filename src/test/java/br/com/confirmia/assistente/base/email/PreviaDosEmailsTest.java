package br.com.confirmia.assistente.base.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * Spec L (CAL.10): grava o HTML de cada modelo em {@code target/emails-previa/} para olhar no navegador antes do merge. O logo aponta para o PNG da pasta (cópia local), já que o endereço de
 * produção só existe depois do deploy. Não envia nada.
 */
class PreviaDosEmailsTest {

	@Test
	void cal10_grava_um_html_por_modelo() throws IOException {
		Path pasta = Path.of("target", "emails-previa");
		Files.createDirectories(pasta);
		Files.copy(Path.of("frontend", "public", "marca", "email", "deu-retorno-logo-horizontal-cor.png"), pasta.resolve("logo.png"),
				java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		var todos = EmailsComAMarcaTest.todos();
		for (var e : todos.entrySet()) {
			Files.writeString(pasta.resolve(e.getKey() + ".html"), e.getValue().html().replace(RegrasDaMarcaNoEmail.LOGO, "logo.png"), StandardCharsets.UTF_8);
		}
		assertThat(todos).hasSize(13);
		try (var arquivos = Files.list(pasta)) {
			assertThat(arquivos.filter(a -> a.toString().endsWith(".html")).count()).isGreaterThanOrEqualTo(13);
		}
		assertThat(Path.of("frontend", "public", "marca", "email", "deu-retorno-logo-horizontal-cor.png")).exists();
	}
}
