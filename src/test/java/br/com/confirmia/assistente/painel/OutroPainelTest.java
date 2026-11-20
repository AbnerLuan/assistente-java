package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * CA05.2 / D3: a conferência booleana do {@code validar_outro_painel}/{@code outro_painel_ligado} do Python
 * (rotas.py:416-490), unitária. {@code true} só com as duas variáveis presentes (depois do strip), o segredo com pelo
 * menos 32 BYTES em UTF-8, diferente do JWT_SECRET (também depois do strip) e a URL válida; cada violação dá
 * {@code false}. Portado de test_spec09_passe.py (CA09.7 e CA09.8).
 *
 * <p>
 * Interface de produção esperada: {@code painel.OutroPainel} com
 * {@code static boolean ligado(String masterSecret, String outroUrl, String jwtSecret)} ({@code null} vale como vazio).
 */
class OutroPainelTest {

	private static final String JWT = "segredo-sintetico-dos-testes-com-mais-de-32-caracteres";
	private static final String MASTER = "master-sintetico-do-painel-0123456789-abcdefghij";
	private static final String URL = "https://atendimento.exemplo.test";
	private static final String S31 = "m".repeat(31);

	private static boolean ligado(String segredo, String url) {
		return OutroPainel.ligado(segredo, url, JWT);
	}

	static Stream<Arguments> validas() {
		return Stream.of(Arguments.of("s".repeat(32), URL), Arguments.of(MASTER, "http://localhost:8001"),
				Arguments.of(MASTER, "HTTPS://ATENDIMENTO.EXEMPLO.TEST"), Arguments.of(MASTER, "https://atendimento.exemplo.test/"),
				Arguments.of(MASTER, "http://127.0.0.1:8000"),
				// 32 bytes em UTF-8 com 16 caracteres: o mínimo é em bytes
				Arguments.of("ç".repeat(16), URL),
				// o strip vem antes de contar
				Arguments.of("  " + "s".repeat(32) + "  ", URL), Arguments.of(MASTER, "  " + URL + "  "),
				Arguments.of(MASTER, "https://atendimento.exemplo.test:8443/painel"));
	}

	@ParameterizedTest
	@MethodSource("validas")
	void ca05_2_configuracao_valida_liga(String segredo, String url) {
		assertThat(ligado(segredo, url)).isTrue();
	}

	static Stream<Arguments> invalidas() {
		return Stream.of(
				// só uma das duas
				Arguments.of(MASTER, ""), Arguments.of(MASTER, "   "), Arguments.of(MASTER, null), Arguments.of("", URL),
				Arguments.of("   ", URL), Arguments.of(null, URL), Arguments.of("", ""), Arguments.of(null, null),
				// segredo curto
				Arguments.of(S31, URL), Arguments.of("  " + S31 + "  ", URL), Arguments.of("ç".repeat(15) + "x", URL),
				// igual ao JWT_SECRET, também com espaço em volta
				Arguments.of(JWT, URL), Arguments.of(" " + JWT + "\n", URL),
				// URL inválida
				Arguments.of(MASTER, "javascript:alert(1)//"), Arguments.of(MASTER, "atendimento.exemplo.test"),
				Arguments.of(MASTER, "//atendimento.exemplo.test"), Arguments.of(MASTER, "https://"),
				Arguments.of(MASTER, "http:/atendimento.exemplo.test"), Arguments.of(MASTER, "https://atendimento.exemplo.test/?x=1"),
				Arguments.of(MASTER, "https://atendimento.exemplo.test#frag"),
				Arguments.of(MASTER, "https://atendimento exemplo.test"), Arguments.of(MASTER, "https://[::1"),
				Arguments.of(MASTER, "https://atendimento.exemplo.test\u0000"),
				Arguments.of(MASTER, "data:text/html,<script>"), Arguments.of(MASTER, "ftp://atendimento.exemplo.test"),
				// usuário e senha na URL iriam para o navegador junto com o passe
				Arguments.of(MASTER, "https://u:p@atendimento.exemplo.test"), Arguments.of(MASTER, "https://u@atendimento.exemplo.test"),
				// porta que não é número ou fora de 0-65535
				Arguments.of(MASTER, "https://atendimento.exemplo.test:abc"), Arguments.of(MASTER, "https://atendimento.exemplo.test:99999"),
				Arguments.of(MASTER, "http://:80"), Arguments.of(MASTER, "https://atendimento.exemplo.test/a\tb"));
	}

	@ParameterizedTest
	@MethodSource("invalidas")
	void ca05_2_cada_violacao_desliga(String segredo, String url) {
		assertThat(ligado(segredo, url)).isFalse();
	}

	@Test
	void ca05_2_jwt_com_espaco_em_volta_tambem_conta_igual_depois_do_strip() {
		assertThat(OutroPainel.ligado(JWT, URL, " " + JWT + " ")).isFalse();
		assertThat(OutroPainel.ligado(" " + JWT + " ", URL, JWT)).isFalse();
	}

	@Test
	void ca05_2_segredo_so_diferente_do_jwt_por_um_caractere_liga() {
		assertThat(OutroPainel.ligado(JWT + "x", URL, JWT)).isTrue();
	}

	@Test
	void ca05_2_sem_jwt_a_comparacao_nao_derruba() {
		assertThat(OutroPainel.ligado(MASTER, URL, null)).isTrue();
		assertThat(OutroPainel.ligado(MASTER, URL, "")).isTrue();
	}
}
