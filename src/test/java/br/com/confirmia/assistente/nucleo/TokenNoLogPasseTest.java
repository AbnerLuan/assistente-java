package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * CA09.12 / D12: o {@code TokenNoLog} ganha a máscara {@code #passe=<valor>} para {@code #passe=[passe]}, sem perder as do
 * webhook e do Bearer. É uma defesa a mais que o Python (log não é contrato): o DEBUG do Spring MVC loga o corpo da
 * resposta do emitir ("Writing [{url=...}]").
 */
class TokenNoLogPasseTest {

	private static final String PASSE = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJhZG1pbiJ9.c2lnbmF0dXJhLWZhbHNhLWRvLXRlc3Rl";

	@Test
	void ca09_12_mascarar_devolve_passe_entre_colchetes() {
		assertThat(TokenNoLog.mascarar("...#passe=abc.def.ghi ...")).isEqualTo("...#passe=[passe] ...");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
			`{url=https://painel.exemplo.invalid/admin/entrar#passe=PASSE}`|`{url=https://painel.exemplo.invalid/admin/entrar#passe=[passe]}`
			`url: #passe=PASSE`|`url: #passe=[passe]`
			`#passe=PASSE`|`#passe=[passe]`
			`"url":"https://x.invalid/admin/entrar#passe=PASSE"`|`"url":"https://x.invalid/admin/entrar#passe=[passe]"`
			`[#passe=PASSE]`|`[#passe=[passe]]`
			`(#passe=PASSE)`|`(#passe=[passe])`
			`a #passe=PASSE, b`|`a #passe=[passe], b`
			`a #passe=PASSE; b`|`a #passe=[passe]; b`
			`a #passe=PASSE'b`|`a #passe=[passe]'b`
			""")
	void ca09_12_o_passe_inteiro_some_ate_o_delimitador(String entrada, String esperado) {
		assertThat(TokenNoLog.mascarar(entrada.replace("PASSE", PASSE))).isEqualTo(esperado.replace("PASSE", PASSE));
	}

	@Test
	void ca09_12_nenhum_pedaco_do_passe_sobra() {
		String saida = TokenNoLog.mascarar("Writing [{url=https://x.invalid/admin/entrar#passe=" + PASSE + "}]");
		for (String parte : PASSE.split("\\.")) {
			assertThat(saida).doesNotContain(parte);
		}
		assertThat(saida).isEqualTo("Writing [{url=https://x.invalid/admin/entrar#passe=[passe]}]");
	}

	@Test
	void ca09_12_varias_ocorrencias_e_idempotente() {
		String texto = "a #passe=" + PASSE + " b #passe=" + PASSE + " c";
		String uma = TokenNoLog.mascarar(texto);
		assertThat(uma).isEqualTo("a #passe=[passe] b #passe=[passe] c");
		assertThat(TokenNoLog.mascarar(uma)).isEqualTo(uma);
	}

	@Test
	void ca09_12_texto_sem_passe_nao_muda_e_nulo_continua_nulo() {
		assertThat(TokenNoLog.mascarar("passe= sem cerquilha")).isEqualTo("passe= sem cerquilha");
		assertThat(TokenNoLog.mascarar("nada aqui")).isEqualTo("nada aqui");
		assertThat(TokenNoLog.mascarar(null)).isNull();
		assertThat(TokenNoLog.mascarar("")).isEmpty();
	}

	@Test
	void ca09_12_as_mascaras_do_webhook_e_do_bearer_continuam() {
		assertThat(TokenNoLog.mascarar("/webhook/evolution/inst/segredo123 Bearer abc.def #passe=" + PASSE))
				.isEqualTo("/webhook/evolution/inst/[token] Bearer [token] #passe=[passe]");
	}

	@Test
	void ca09_12_texto_enorme_nao_trava_a_mascara() {
		String enorme = "#passe=".repeat(20000) + "a".repeat(200000);
		Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () -> TokenNoLog.mascarar(enorme));
		assertThat(TokenNoLog.mascarar(enorme)).doesNotContain("aaaaaaaaaaaaaaaa");
	}
}
