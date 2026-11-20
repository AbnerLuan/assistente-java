package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * CA09.10 / D10: {@code OutroPainel.validar} com as mensagens EXATAS do {@code validar_outro_painel} do Python
 * (rotas.py:441-463); cita a variável e nunca o valor.
 *
 * <p>
 * Interface de produção esperada: {@code static void OutroPainel.validar(String masterSecret, String outroUrl, String jwtSecret)}
 * (null vale como vazio) que lança {@code painel.ErroConfiguracaoPainel extends RuntimeException}; sem exceção quando as duas
 * estão vazias (depois do strip) e quando tudo vale.
 */
class OutroPainelValidarTest {

	private static final String JWT = "segredo-sintetico-dos-testes-com-mais-de-32-caracteres";
	private static final String MASTER = "master-sintetico-do-painel-0123456789-abcdefghij";
	private static final String URL = "https://atendimento.exemplo.test";
	private static final String SEM_SEGREDO = "PAINEL_OUTRO_URL preenchida sem PAINEL_MASTER_SECRET: preencha as duas (o mesmo "
			+ "PAINEL_MASTER_SECRET nas duas instalações) ou deixe as duas vazias";
	private static final String SEM_URL = "PAINEL_MASTER_SECRET preenchido sem PAINEL_OUTRO_URL: preencha as duas ou deixe as duas vazias";
	private static final String CURTO = "PAINEL_MASTER_SECRET curto demais: precisa de pelo menos 32 bytes";
	private static final String IGUAL = "PAINEL_MASTER_SECRET não pode ser igual ao JWT_SECRET: gere outro valor";
	private static final String URL_RUIM = "PAINEL_OUTRO_URL inválida: precisa começar com https:// ou http:// e ter o endereço "
			+ "do outro painel, com porta numérica (se houver) e sem usuário, senha, ? ou #";

	static Stream<Arguments> invalidas() {
		return Stream.of(Arguments.of(MASTER, "", SEM_URL), Arguments.of(MASTER, "   ", SEM_URL),
				Arguments.of(MASTER, null, SEM_URL), Arguments.of("", URL, SEM_SEGREDO), Arguments.of("   ", URL, SEM_SEGREDO),
				Arguments.of(null, URL, SEM_SEGREDO), Arguments.of("m".repeat(31), URL, CURTO),
				Arguments.of("  " + "m".repeat(31) + "  ", URL, CURTO), Arguments.of("ç".repeat(15) + "x", URL, CURTO),
				Arguments.of(JWT, URL, IGUAL), Arguments.of(" " + JWT + "\n", URL, IGUAL),
				Arguments.of(MASTER, "ftp://atendimento.exemplo.test", URL_RUIM),
				Arguments.of(MASTER, "javascript:alert(1)//", URL_RUIM), Arguments.of(MASTER, "atendimento.exemplo.test", URL_RUIM),
				Arguments.of(MASTER, "//atendimento.exemplo.test", URL_RUIM), Arguments.of(MASTER, "https://", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento.exemplo.test/?x=1", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento.exemplo.test#f", URL_RUIM),
				Arguments.of(MASTER, "https://u:p@atendimento.exemplo.test", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento.exemplo.test:99999", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento.exemplo.test:abc", URL_RUIM),
				Arguments.of(MASTER, "https://[::1", URL_RUIM));
	}

	@ParameterizedTest
	@MethodSource("invalidas")
	void ca09_10_cada_violacao_lanca_a_mensagem_exata_do_python_e_nunca_o_valor(String segredo, String url, String mensagem) {
		assertThatThrownBy(() -> OutroPainel.validar(segredo, url, JWT)).isInstanceOf(ErroConfiguracaoPainel.class)
			.isInstanceOf(RuntimeException.class)
			.hasMessage(mensagem);
		assertThat(OutroPainel.ligado(segredo, url, JWT)).as("a conferência booleana concorda").isFalse();
		for (String valor : new String[] { segredo, url }) {
			if (valor != null && valor.strip().length() >= 8 && !valor.strip().startsWith("http")) {
				assertThat(mensagem).doesNotContain(valor.strip());
			}
		}
	}

	static Stream<Arguments> validas() {
		return Stream.of(Arguments.of("s".repeat(32), URL), Arguments.of(MASTER, "http://localhost:8001"),
				Arguments.of(MASTER, "HTTPS://ATENDIMENTO.EXEMPLO.TEST"), Arguments.of(MASTER, URL + "/"),
				Arguments.of(MASTER, "http://127.0.0.1:8000"), Arguments.of("ç".repeat(16), URL),
				Arguments.of("  " + MASTER + "  ", "  " + URL + "  "));
	}

	@ParameterizedTest
	@MethodSource("validas")
	void ca09_10_configuracao_valida_nao_lanca_e_liga(String segredo, String url) {
		assertThatCode(() -> OutroPainel.validar(segredo, url, JWT)).doesNotThrowAnyException();
		assertThat(OutroPainel.ligado(segredo, url, JWT)).isTrue();
	}

	@Test
	void ca09_10_as_duas_vazias_depois_do_strip_ficam_desligadas_sem_lancar() {
		assertThatCode(() -> OutroPainel.validar("", "", JWT)).doesNotThrowAnyException();
		assertThatCode(() -> OutroPainel.validar("  ", "\t\n", JWT)).doesNotThrowAnyException();
		assertThatCode(() -> OutroPainel.validar(null, null, JWT)).doesNotThrowAnyException();
		assertThatCode(() -> OutroPainel.validar("", "", null)).doesNotThrowAnyException();
		assertThat(OutroPainel.ligado("", "", JWT)).isFalse();
	}

	@Test
	void ca09_10_a_ordem_das_conferencias_e_a_do_python() {
		// sem segredo antes de tudo; curto antes de igual ao JWT; igual ao JWT antes da URL
		assertThatThrownBy(() -> OutroPainel.validar("", "ftp://x", JWT)).hasMessage(SEM_SEGREDO);
		assertThatThrownBy(() -> OutroPainel.validar("curto", "", JWT)).hasMessage(SEM_URL);
		assertThatThrownBy(() -> OutroPainel.validar("curto", "ftp://x", JWT)).hasMessage(CURTO);
		assertThatThrownBy(() -> OutroPainel.validar("curto", "ftp://x", "curto")).hasMessage(CURTO);
		assertThatThrownBy(() -> OutroPainel.validar(JWT, "ftp://x", JWT)).hasMessage(IGUAL);
	}

	@Test
	void ca09_10_a_mensagem_nao_traz_o_jwt_secret_nem_o_valor_do_segredo_igual() {
		assertThatThrownBy(() -> OutroPainel.validar(JWT, URL, JWT)).satisfies(e -> {
			assertThat(e.getMessage()).doesNotContain(JWT).doesNotContain(URL);
		});
	}
}
