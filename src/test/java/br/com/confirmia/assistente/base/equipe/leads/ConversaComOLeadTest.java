package br.com.confirmia.assistente.base.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

/** Spec LD, CALD.14 (unidade): a montagem do link wa.me com a mensagem sugerida codificada. */
class ConversaComOLeadTest {

	@Test
	void cald14_o_link_leva_o_numero_e_a_mensagem_sugerida_codificada() {
		String link = ConversaComOLead.link("5542900000001", "Ana & Cia", "Ju");
		assertThat(link).startsWith("https://wa.me/5542900000001?text=");
		String texto = link.substring(link.indexOf("?text=") + 6);
		assertThat(texto).doesNotContain(" ").doesNotContain("&").doesNotContain("+").contains("%20");
		assertThat(URLDecoder.decode(texto, StandardCharsets.UTF_8)).isEqualTo(
				"Oi, Ana & Cia! Aqui é Ju, da Deu Retorno. Vi que você deixou seu contato no site. Posso te contar em 2 minutos como funciona?");
		assertThat(URI.create(link).getRawQuery()).isEqualTo("text=" + texto);
	}
}
