package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** Spec L (CAL.8): o PNG do logo dos e-mails sai da rota estática do painel com {@code image/png} e cache de 7 dias; o resto continua sem cache (spec 18b). */
class LogoDoEmailNoPainelTest extends TesteBase {

	private static final Path PASTA = pasta();

	private static Path pasta() {
		try {
			Path p = Files.createTempDirectory("painel-logo-").resolve("static");
			Files.createDirectories(p.resolve("marca/email"));
			Files.writeString(p.resolve("index.html"), "<html>INDICE</html>", StandardCharsets.UTF_8);
			Files.writeString(p.resolve("marca/outro.png"), "x", StandardCharsets.UTF_8);
			Files.copy(Path.of("frontend", "public", "marca", "email", "deu-retorno-logo-horizontal-cor.png"),
					p.resolve("marca/email/deu-retorno-logo-horizontal-cor.png"));
			return p;
		}
		catch (IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
	}

	@DynamicPropertySource
	static void pastaDoPainel(DynamicPropertyRegistry registro) {
		registro.add("assistente.painel.dir", PASTA::toString);
	}

	@Test
	void cal8_o_logo_do_email_sai_como_png_com_cache_longo() throws Exception {
		var r = mvc.perform(MockMvcRequestBuilders.get("/admin/marca/email/deu-retorno-logo-horizontal-cor.png")).andReturn().getResponse();
		assertThat(r.getStatus()).isEqualTo(200);
		assertThat(r.getHeader("Content-Type")).isEqualTo("image/png");
		assertThat(r.getHeader("Cache-Control")).isEqualTo("public, max-age=604800");
		byte[] corpo = r.getContentAsByteArray();
		assertThat(corpo).startsWith((byte) 0x89, 'P', 'N', 'G');
	}

	@Test
	void cal8_so_o_caminho_do_email_ganha_cache() throws Exception {
		var r = mvc.perform(MockMvcRequestBuilders.get("/admin/marca/outro.png")).andReturn().getResponse();
		assertThat(r.getStatus()).isEqualTo(200);
		assertThat(r.getHeader("Cache-Control")).isNull();
	}
}
