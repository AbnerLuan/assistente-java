package br.com.confirmia.assistente.sessao;

import static br.com.confirmia.assistente.sessao.PasseBase.MASTER;
import static br.com.confirmia.assistente.sessao.PasseBase.URL_ATENDIMENTO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.painel.ErroConfiguracaoPainel;

/**
 * CA09.10 (D10): a configuração inválida do outro painel impede a subida do contexto, com a mensagem exata do Python
 * (cita a variável, nunca o valor), e o banco fica intacto (nenhuma escrita antes da validação). Configuração válida sobe
 * e fica ligada; as duas vazias sobem desligadas.
 */
@ExtendWith(OutputCaptureExtension.class)
class PasseSubidaTest {

	static final String JWT = "segredo-sintetico-dos-testes-com-mais-de-32-caracteres";
	static final String SEM_SEGREDO = "PAINEL_OUTRO_URL preenchida sem PAINEL_MASTER_SECRET: preencha as duas (o mesmo "
			+ "PAINEL_MASTER_SECRET nas duas instalações) ou deixe as duas vazias";
	static final String SEM_URL = "PAINEL_MASTER_SECRET preenchido sem PAINEL_OUTRO_URL: preencha as duas ou deixe as duas vazias";
	static final String CURTO = "PAINEL_MASTER_SECRET curto demais: precisa de pelo menos 32 bytes";
	static final String IGUAL = "PAINEL_MASTER_SECRET não pode ser igual ao JWT_SECRET: gere outro valor";
	static final String URL_RUIM = "PAINEL_OUTRO_URL inválida: precisa começar com https:// ou http:// e ter o endereço do "
			+ "outro painel, com porta numérica (se houver) e sem usuário, senha, ? ou #";
	static final String S31 = "s".repeat(31);
	static final String INVALIDA = "ftp://painel.exemplo.invalid";

	static Stream<Arguments> invalidas() {
		return Stream.of(Arguments.of(MASTER, "", SEM_URL), Arguments.of(MASTER, "   ", SEM_URL),
				Arguments.of("", URL_ATENDIMENTO, SEM_SEGREDO), Arguments.of("   ", URL_ATENDIMENTO, SEM_SEGREDO),
				Arguments.of(S31, URL_ATENDIMENTO, CURTO), Arguments.of("  " + S31 + "  ", URL_ATENDIMENTO, CURTO),
				Arguments.of(JWT, URL_ATENDIMENTO, IGUAL), Arguments.of(" " + JWT + "\n", URL_ATENDIMENTO, IGUAL),
				Arguments.of(MASTER, INVALIDA, URL_RUIM), Arguments.of(MASTER, "javascript:alert(1)//", URL_RUIM),
				Arguments.of(MASTER, "atendimento.exemplo.invalid", URL_RUIM),
				Arguments.of(MASTER, "//atendimento.exemplo.invalid", URL_RUIM), Arguments.of(MASTER, "https://", URL_RUIM),
				Arguments.of(MASTER, "http:/atendimento.exemplo.invalid", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento.exemplo.invalid/?x=1", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento.exemplo.invalid#frag", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento exemplo.invalid", URL_RUIM),
				Arguments.of(MASTER, "https://[::1", URL_RUIM),
				Arguments.of(MASTER, "https://atendimento.exemplo.invalid\u0000", URL_RUIM),
				Arguments.of(MASTER, "data:text/html,<script>", URL_RUIM),
				// a regra do segredo curto é em BYTES: 15 "ç" + "x" = 31 bytes em 16 caracteres
				Arguments.of("ç".repeat(15) + "x", URL_ATENDIMENTO, CURTO));
	}

	@ParameterizedTest
	@MethodSource("invalidas")
	void ca09_10_subida_falha_e_cita_a_variavel_nunca_o_valor(String segredo, String url, String esperada,
			CapturedOutput saida) {
		// port: test_spec09_passe.py::test_ca09_7_subida_falha_e_cita_a_variavel_nunca_o_valor (20 casos)
		// port: test_spec09_passe.py::test_ca09_7_segredo_de_31_bytes_com_acento_falha (o último)
		// port: test_spec09_passe.py::test_ca09_7_lifespan_chama_a_validacao_antes_do_bootstrap
		Path banco = PaineisDeTeste.novoBanco();
		String antes = PaineisDeTeste.despejo(banco);
		assertThatThrownBy(() -> PaineisDeTeste.subir("PESSOAL", JWT, banco, segredo, url)).satisfies(erro -> {
			var causas = PaineisDeTeste.mensagensDaCausa(erro);
			assertThat(causas).anyMatch(c -> c.startsWith(ErroConfiguracaoPainel.class.getName() + ": " + esperada));
			String tudo = String.join("\n", causas);
			assertThat(tudo).contains(esperada.substring(0, esperada.indexOf(' ')));
			for (String valor : new String[] { segredo.strip(), url.strip() }) {
				// "https://" sozinho é o próprio texto da instrução
				if (valor.length() >= 4 && !valor.equals("https://") && !valor.equals("http://")) {
					assertThat(tudo).as("valor da variável na mensagem").doesNotContain(valor);
				}
			}
			assertThat(tudo).doesNotContain(JWT);
		});
		for (String valor : new String[] { segredo.strip(), JWT }) {
			if (valor.length() >= 8) {
				assertThat(saida.getAll()).doesNotContain(valor);
			}
		}
		assertThat(PaineisDeTeste.despejo(banco)).as("banco intacto: nenhuma linha nova em tabela alguma").isEqualTo(antes);
	}

	static Stream<Arguments> validas() {
		return Stream.of(Arguments.of("s".repeat(32), URL_ATENDIMENTO), Arguments.of(MASTER, "http://localhost:8001"),
				Arguments.of(MASTER, "HTTPS://ATENDIMENTO.EXEMPLO.INVALID"),
				Arguments.of(MASTER, "https://atendimento.exemplo.invalid/"), Arguments.of(MASTER, "http://127.0.0.1:8000"),
				Arguments.of("ç".repeat(16), URL_ATENDIMENTO));
	}

	@ParameterizedTest
	@MethodSource("validas")
	void ca09_10_configuracoes_validas_sobem_e_ficam_ligadas(String segredo, String url) throws Exception {
		// port: test_spec09_passe.py::test_ca09_7_configuracoes_validas_sobem (6 casos, inclusive ç x16 = 32 bytes)
		try (var painel = PaineisDeTeste.painel("PESSOAL", JWT, PaineisDeTeste.novoBanco(), segredo, url)) {
			PaineisDeTeste.RELOGIO.definir(br.com.confirmia.assistente.nucleo.RelogioDeTeste.INICIO);
			var r = painel.mvc().perform(MockMvcRequestBuilders.get("/api/status")
				.header("Authorization", "Bearer " + PasseDoisPaineisTest.tokenDoDono(JWT))).andReturn();
			assertThat(r.getResponse().getStatus()).isEqualTo(200);
			String corpo = new String(r.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
			assertThat(corpo).contains("\"outro_painel\":true");
			assertThat(corpo).doesNotContain(url.strip()).doesNotContain(segredo.strip());
		}
	}

	@ParameterizedTest
	@MethodSource("vazias")
	void ca09_10_as_duas_vazias_sobem_desligadas(String segredo, String url) throws Exception {
		try (var painel = PaineisDeTeste.painel("PESSOAL", JWT, PaineisDeTeste.novoBanco(), segredo, url)) {
			PaineisDeTeste.RELOGIO.definir(br.com.confirmia.assistente.nucleo.RelogioDeTeste.INICIO);
			var r = painel.mvc().perform(MockMvcRequestBuilders.get("/api/status")
				.header("Authorization", "Bearer " + PasseDoisPaineisTest.tokenDoDono(JWT))).andReturn();
			assertThat(new String(r.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8))
				.contains("\"outro_painel\":false");
			var passe = painel.mvc().perform(MockMvcRequestBuilders.post("/api/auth/passe")
				.header("Authorization", "Bearer " + PasseDoisPaineisTest.tokenDoDono(JWT))).andReturn();
			assertThat(passe.getResponse().getStatus()).isEqualTo(404);
		}
	}

	static Stream<Arguments> vazias() {
		return Stream.of(Arguments.of("", ""), Arguments.of("   ", "  \n"));
	}

	@Test
	void ca09_10_segredo_de_15_c_cedilha_mais_x_31_bytes_falha_citando_a_variavel() {
		var banco = PaineisDeTeste.novoBanco();
		assertThatThrownBy(() -> PaineisDeTeste.subir("ATENDIMENTO", JWT, banco, "ç".repeat(15) + "x", URL_ATENDIMENTO))
			.satisfies(e -> assertThat(String.join("\n", PaineisDeTeste.mensagensDaCausa(e))).contains("PAINEL_MASTER_SECRET"));
	}
}
