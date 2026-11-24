package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;

import br.com.confirmia.assistente.base.teste.TesteBase;
import br.com.confirmia.assistente.logs.TokenNoLog;

/**
 * CA11a.9 (D9) e o port de {@code painel/test_spec30_registro.py}: o {@code TokenNoLog} passa a trocar por {@code ***} o VALOR do
 * CENTRAL_TOKEN (8 ou mais caracteres, com e sem os espaços do .env), em todo log, como o {@code mascarar_segredos} do Python. O
 * primeiro teste confere que a SUBIDA registra o token (contexto novo, sem a ajuda do setup das outras classes); os demais usam a
 * interface de produção esperada {@code TokenNoLog.definirTokenDaCentral(String)}.
 */
@DirtiesContext(classMode = ClassMode.BEFORE_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Timeout(120)
class CentralTokenNoLogTest extends TesteBase {

	@AfterEach
	void limpar() {
		TokenNoLog.definirTokenDaCentral(null);
	}

	@Test
	@Order(1)
	void ca11a_9_a_subida_registra_o_token_da_central_no_token_no_log() {
		assertThat(TokenNoLog.mascarar("x tok-sintetico-central-0001 y")).isEqualTo("x *** y");
		assertThat(TokenNoLog.mascarar("x tok-sintet y")).isEqualTo("x tok-sintet y");
	}

	// port: test_ca30_2_valor_com_espaco_ou_cr_no_env_vale_pela_forma_com_strip
	@ParameterizedTest
	@ValueSource(strings = {"  abcdefgh12345  ", "abcdefgh12345\r", "abcdefgh12345\r\n", "\tabcdefgh12345 "})
	@Order(2)
	void ca11a_9_valor_com_espaco_ou_cr_no_env_vale_pela_forma_com_strip(String valor) {
		TokenNoLog.definirTokenDaCentral(valor);
		assertThat(TokenNoLog.mascarar("token abcdefgh12345 fim")).isEqualTo("token *** fim");
		assertThat(TokenNoLog.mascarar("cru [" + valor + "] fim")).isEqualTo("cru [***] fim");
	}

	// port: test_ca30_2_segredo_curto_nao_vira_mascara_em_texto_comum, test_ca30_2_oito_caracteres_ja_entra
	@Test
	@Order(3)
	void ca11a_9_so_8_ou_mais_caracteres_viram_mascara() {
		TokenNoLog.definirTokenDaCentral("1234567");
		assertThat(TokenNoLog.mascarar("abc def 1234567 abcabc")).isEqualTo("abc def 1234567 abcabc");
		TokenNoLog.definirTokenDaCentral("12345678");
		assertThat(TokenNoLog.mascarar("a 12345678 b")).isEqualTo("a *** b");
	}

	// port: test_ca30_2_segredo_vazio_ou_so_espacos_nao_apaga_o_texto
	@Test
	@Order(4)
	void ca11a_9_token_vazio_ou_so_de_espacos_nao_apaga_o_texto() {
		for (String vazio : new String[]{"", "        ", null, " \t\r\n   "}) {
			TokenNoLog.definirTokenDaCentral(vazio);
			assertThat(TokenNoLog.mascarar("texto  com   espacos")).isEqualTo("texto  com   espacos");
		}
	}

	@Test
	@Order(5)
	void ca11a_9_o_token_e_literal_nao_regex_e_todas_as_ocorrencias_saem() {
		TokenNoLog.definirTokenDaCentral("a.b*c+d(e)f[g]");
		assertThat(TokenNoLog.mascarar("1 a.b*c+d(e)f[g] 2 a.b*c+d(e)f[g]a.b*c+d(e)f[g] 3 axb*c+d(e)f[g]"))
				.isEqualTo("1 *** 2 ****** 3 axb*c+d(e)f[g]");
	}

	@Test
	@Order(6)
	void ca11a_9_continua_trocando_bearer_e_o_token_do_webhook_como_antes() {
		TokenNoLog.definirTokenDaCentral("tok-sintetico-central-0001");
		assertThat(TokenNoLog.mascarar("Authorization: Bearer abc.DEF-123")).contains("Bearer [token]").doesNotContain("abc.DEF");
		assertThat(TokenNoLog.mascarar("/webhook/evolution/teste/SEGREDO123 e tok-sintetico-central-0001"))
				.isEqualTo("/webhook/evolution/teste/[token] e ***");
		assertThat(TokenNoLog.mascarar(null)).isNull();
		assertThat(TokenNoLog.mascarar("")).isEmpty();
	}

	@Test
	@Order(7)
	void ca11a_9_trocar_o_token_depois_vale_o_novo_e_esquece_o_antigo() {
		TokenNoLog.definirTokenDaCentral("primeiro-token-0001");
		TokenNoLog.definirTokenDaCentral("segundo-token-0002");
		assertThat(TokenNoLog.mascarar("primeiro-token-0001 segundo-token-0002")).isEqualTo("primeiro-token-0001 ***");
	}

	// port: test_ca30_2_ponta_a_ponta_mensagem_args_e_traceback (pelo appender de verdade, com as regras do logback-spring.xml)
	@Test
	@Order(8)
	void ca11a_9_ponta_a_ponta_mensagem_argumentos_e_pilha_pelo_console() {
		String token = "Sint-central-com-espaco";
		TokenNoLog.definirTokenDaCentral("  " + token + "  ");
		try (var saida = new LogCompleto()) {
			var log = LoggerFactory.getLogger("br.com.confirmia.assistente.teste.central");
			log.info("na mensagem: " + token + " fim");
			log.info("nos args: {} | {}", token, java.util.List.of(token));
			try {
				throw new RuntimeException("falhou com " + token);
			}
			catch (RuntimeException e) {
				log.error("na pilha", e);
			}
			try {
				try {
					throw new IllegalStateException("causa " + token);
				}
				catch (IllegalStateException causa) {
					throw new RuntimeException("encadeado", causa);
				}
			}
			catch (RuntimeException e) {
				log.error("encadeada", e);
			}
			String tudo = saida.tudo();
			assertThat(tudo).doesNotContain(token);
			assertThat(tudo).contains("na mensagem: *** fim").contains("falhou com ***").contains("causa ***");
		}
	}

	@Test
	@Order(9)
	void ca11a_9_valor_no_meio_de_uma_linha_de_debug_do_cliente_http_sai_mascarado() {
		TokenNoLog.definirTokenDaCentral("tok-sintetico-central-0001");
		try (var saida = new LogCompleto()) {
			LoggerFactory.getLogger("org.apache.hc.client5.http.headers")
					.debug("http-outgoing-1 >> Authorization: Bearer tok-sintetico-central-0001");
			LoggerFactory.getLogger("org.apache.hc.client5.http.wire")
					.debug("http-outgoing-1 >> \"Idempotency-Key: x[\\r][\\n]\" tok-sintetico-central-0001");
			assertThat(saida.tudo()).doesNotContain("tok-sintetico-central-0001");
		}
	}
}
