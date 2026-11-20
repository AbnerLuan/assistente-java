package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** CA09.11: recurso desligado (as duas variáveis vazias) ou com configuração inválida em execução. */
class PasseDesligadoTest extends PasseBase {

	private static final String S31 = "s".repeat(31);

	@Test
	void ca09_11_desligado_status_false_e_rotas_404() {
		// port: test_spec09_passe.py::test_ca09_8_desligado_status_false_e_rotas_404
		String valido = passe();
		desligar();
		var s = obter("/api/status", tokenDoDono());
		assertThat(status(s)).isEqualTo(200);
		assertThat(corpo(s).get("outro_painel").asBoolean()).isFalse();
		assertThat(texto(s)).doesNotContain("url").doesNotContain("PAINEL");
		var e = emitirComo(tokenDoDono());
		assertThat(status(e)).isEqualTo(404);
		assertThat(corpo(e).toString()).isEqualTo("{\"detail\":\"Not Found\"}");
		assertThat(texto(e)).doesNotContain("passe=");
		var t = trocar(valido);
		assertThat(status(t)).isEqualTo(404);
		assertThat(corpo(t).toString()).isEqualTo("{\"detail\":\"Not Found\"}");
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_11_desligado_dez_trocas_404_nao_contam_falha_e_o_login_do_dono_continua_200() {
		// port: test_spec09_passe.py::test_ca09_8_desligado_trocar_nao_conta_falha
		desligar();
		for (int i = 0; i < 10; i++) {
			assertThat(status(trocar("lixo"))).isEqualTo(404);
		}
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
	}

	@Test
	void ca09_11_desligado_corpo_de_10mb_da_404_sem_ler_nem_contar_falha() {
		// port: test_spec09_passe.py::test_ca09_8_desligado_corpo_enorme_404_sem_ler
		desligar();
		byte[] enorme = new byte[10 * 1024 * 1024];
		java.util.Arrays.fill(enorme, (byte) 'a');
		for (int i = 0; i < 7; i++) {
			assertThat(status(trocarCru(enorme))).isEqualTo(404);
			assertThat(status(trocarCru(enorme, "application/json", String.valueOf(enorme.length), null))).isEqualTo(404);
			assertThat(status(trocarCru(enorme, "application/json", "²", null))).isEqualTo(404);
		}
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
		assertThat(jtiUsados()).isEmpty();
	}

	static Stream<Arguments> invalidasEmExecucao() {
		return Stream.of(Arguments.of(MASTER, ""), Arguments.of("", URL_ATENDIMENTO), Arguments.of(S31, URL_ATENDIMENTO),
				Arguments.of(SEGREDO, URL_ATENDIMENTO), Arguments.of(MASTER, "ftp://painel.exemplo.invalid"),
				Arguments.of(" " + SEGREDO + "\n", URL_ATENDIMENTO), Arguments.of(MASTER, "https://u:p@x.invalid"),
				Arguments.of(MASTER, "https://x.invalid:99999"));
	}

	@ParameterizedTest
	@MethodSource("invalidasEmExecucao")
	void ca09_11_config_invalida_em_execucao_vira_desligado(String segredo, String url) {
		// port: test_spec09_passe.py::test_ca09_8_config_invalida_em_execucao_vira_desligado (5 casos + 3 a mais)
		configurar(segredo, url);
		var s = obter("/api/status", tokenDoDono());
		assertThat(corpo(s).get("outro_painel").asBoolean()).isFalse();
		assertThat(status(emitirComo(tokenDoDono()))).isEqualTo(404);
		if (!segredo.isEmpty()) {
			assertThat(status(trocar(passeCom(segredo.strip(), java.util.Map.of())))).isEqualTo(404);
		}
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_11_ligado_status_true_sem_a_url() {
		// port: test_spec09_passe.py::test_ca09_8_ligado_status_true_sem_url
		var s = obter("/api/status", tokenDoDono());
		assertThat(corpo(s).get("outro_painel").asBoolean()).isTrue();
		assertThat(texto(s)).doesNotContain(URL_ATENDIMENTO).doesNotContain("atendimento.exemplo");
	}

	@Test
	void ca09_11_ligar_de_novo_em_execucao_volta_a_valer_sem_reiniciar() {
		desligar();
		assertThat(status(emitirComo(tokenDoDono()))).isEqualTo(404);
		configurar(MASTER, URL_ATENDIMENTO);
		registrar(corpo(emitirComo(tokenDoDono())).get("url").asString().split("#passe=", 2)[1]);
		configurar("outro-mestre-com-mais-de-32-bytes-0123456789", URL_ATENDIMENTO);
		// o mestre mudou em execução: o passe assinado com o antigo é recusado
		recusado(trocar(passe()));
	}
}
