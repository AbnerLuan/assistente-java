package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA04.1 com a ADMIN_PASSWORD com emoji (outro contexto): o JSON manda o emoji cru ou como par \\uXXXX. */
@TestPropertySource(properties = "assistente.teste.senha-do-dono=chave🔑")
class LoginDoDonoComSenhaUnicodeTest extends BaseDeSessao {

	private int cru(String corpo) {
		return status(enviar("POST", "/api/auth/login", null, corpo.getBytes(StandardCharsets.UTF_8),
				"application/json", null));
	}

	@Test
	void ca04_1_par_de_surrogates_escapado_vale_como_emoji() {
		// port: test_login_par_de_surrogates_escapado_vale_como_emoji
		assertThat(cru("{\"usuario\": \"dono\", \"senha\": \"chave🔑\"}")).isEqualTo(200);
		assertThat(cru("{\"usuario\": \"dono\", \"senha\": \"chave\\ud83d\\udd11\"}")).isEqualTo(200);
		assertThat(cru("{\"usuario\": \"dono\", \"senha\": \"chave\\ud83d\"}")).isEqualTo(401);
	}

	@Test
	void ca04_1_senha_unicode_certa_e_uma_a_mais_errada() {
		// port: test_login_senha_unicode_e_enorme_certa
		assertThat(status(entrarComoDono("chave🔑"))).isEqualTo(200);
		assertThat(status(entrarComoDono("chave🔑x"))).isEqualTo(401);
	}
}
