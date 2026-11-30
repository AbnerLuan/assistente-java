package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * Spec Z, E9 (CAZ.9): o index.html é um só para os dois perfis; o servidor troca o título de antes do Angular carregar pelo do perfil. No ATENDIMENTO é "Deu Retorno"; no PESSOAL
 * fica o que o arquivo traz ("Assistente - Painel"). O resto do arquivo não muda.
 */
abstract class BaseDoTituloDoIndice extends TesteBase {

	static final String INDICE = "<!doctype html><html lang=\"pt-BR\" data-beasties-container><head><title>Assistente - Painel</title><base href=\"/\"></head><body><app-root></app-root></body></html>";
	private static final Path PASTA = criarPasta();

	private static Path criarPasta() {
		try {
			return Files.createTempDirectory("titulo-do-indice-");
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	@DynamicPropertySource
	static void pastaDoPainel(DynamicPropertyRegistry registro) {
		registro.add("assistente.painel.dir", PASTA::toString);
	}

	@BeforeEach
	void semearOIndice() throws IOException {
		Files.writeString(PASTA.resolve("index.html"), INDICE, StandardCharsets.UTF_8);
	}

	/** O título que o servidor entrega nas rotas do app (a raiz do painel e um deep link). */
	abstract String tituloEsperado();

	/** O que o servidor acrescenta ao arquivo além do título (spec U5, U22): nada no PESSOAL; no ATENDIMENTO, o perfil no html e o script do tema. */
	String indiceEsperado() {
		return INDICE.replace("<title>Assistente - Painel</title>", "<title>" + tituloEsperado() + "</title>");
	}

	@Test
	void ca_z_9_o_deep_link_e_a_raiz_do_painel_levam_o_titulo_do_perfil_e_o_resto_do_arquivo_intacto() throws Exception {
		for (String uri : new String[]{"/admin/", "/admin/login", "/admin/termos/privacidade/2", "/admin/index.html"}) {
			MvcResult r = mvc.perform(MockMvcRequestBuilders.get(uri)).andReturn();
			assertThat(status(r)).as(uri).isEqualTo(200);
			assertThat(texto(r)).as(uri).isEqualTo(indiceEsperado());
			assertThat(r.getResponse().getHeader("Cache-Control")).as(uri).isEqualTo("no-cache");
		}
	}
}
