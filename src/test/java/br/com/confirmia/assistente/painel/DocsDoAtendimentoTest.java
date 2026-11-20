package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

/**
 * CA05.4 no ATENDIMENTO: o guia é {@code guia-atendimento.md}; {@code /api/docs/integracao} serve
 * {@code contrato-gateway-empresa.md} e exige a função {@code atendimento_integracao} com nível {@code ver} (403 com o
 * nome da função). Portado de test_spec17_integracao.py (CA17.1 e o contrato).
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class DocsDoAtendimentoTest extends DocsBase {

	private static final String CONTRATO = "contrato-gateway-empresa.md";
	private static final String TEXTO = "# Contrato do gateway\n\nAção, coração, 日本語.\n";

	private String integracaoDoDono() {
		return tokenDoDono();
	}

	@Test
	void ca05_4_o_dono_le_o_contrato_em_markdown_utf8() {
		escreverDoc(CONTRATO, TEXTO);
		var r = obter("/api/docs/integracao", integracaoDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo(TEXTO);
		assertThat(tipo(r)).isEqualTo("text/markdown;charset=utf-8");
	}

	@Test
	void ca05_4_o_contrato_nao_depende_dos_guias_e_os_guias_nao_dependem_do_contrato() {
		escreverDoc(CONTRATO, TEXTO);
		escreverDoc("guia-atendimento.md", "# Guia\n");
		assertThat(texto(obter("/api/docs", integracaoDoDono()))).isEqualTo("# Guia\n");
		assertThat(texto(obter("/api/docs/integracao", integracaoDoDono()))).isEqualTo(TEXTO);
	}

	@Test
	void ca05_4_ver_e_editar_leem_e_so_a_funcao_certa_vale() {
		escreverDoc(CONTRATO, TEXTO);
		for (String nivel : new String[] { "ver", "editar" }) {
			var r = obter("/api/docs/integracao", usuario("integrador-" + nivel, Map.of("atendimento_integracao", nivel)));
			assertThat(status(r)).as(nivel).isEqualTo(200);
			assertThat(texto(r)).isEqualTo(TEXTO);
		}
	}

	@Test
	void ca05_4_sem_a_funcao_da_403_atendimento_integracao_mesmo_com_todas_as_outras() {
		escreverDoc(CONTRATO, TEXTO);
		espera(obter("/api/docs/integracao", usuario("sem-nada")), 403, "atendimento_integracao");
		var outras = Map.of("numeros", "editar", "conversas", "editar", "atendimento_indicadores", "ver",
				"atendimento_conversas", "editar", "atendimento_config", "editar");
		var r = obter("/api/docs/integracao", usuario("todas-menos-integracao", outras));
		espera(r, 403, "atendimento_integracao");
		assertThat(texto(r)).doesNotContain("Contrato do gateway");
		// o nível "nenhum" não existe no banco (CHECK nivel IN ('ver','editar')): usuário sem nenhuma linha dá 403
		espera(obter("/api/docs/integracao", usuario("nenhum", Map.of())), 403, "atendimento_integracao");
	}

	@Test
	void ca05_4_sem_token_ou_token_ruim_da_401() {
		escreverDoc(CONTRATO, TEXTO);
		espera(obter("/api/docs/integracao", null), 401, AUSENTE);
		espera(obter("/api/docs/integracao", "lixo"), 401, INVALIDO);
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-5))), SEGREDO);
		espera(obter("/api/docs/integracao", expirado), 401, INVALIDO);
	}

	@Test
	void ca05_4_contrato_ausente_da_404_com_o_texto_exato_sem_caminho_absoluto() {
		var r = obter("/api/docs/integracao", integracaoDoDono());
		espera(r, 404, "Contrato não encontrado: crie docs/" + CONTRATO + " na raiz do projeto");
		assertThat(texto(r)).doesNotContain(DOCS.toString());
	}

	@Test
	void ca05_4_contrato_em_latin1_da_422_e_com_bom_perde_o_bom() {
		escreverDoc(CONTRATO, "# Contrato com ação".getBytes(StandardCharsets.ISO_8859_1));
		var r = obter("/api/docs/integracao", integracaoDoDono());
		espera(r, 422, "docs/" + CONTRATO + " não está em UTF-8: salve o arquivo como UTF-8");
		assertThat(texto(r)).doesNotContain(DOCS.toString());
		escreverDoc(CONTRATO, "\uFEFF# Contrato\r\nlinha\r\n");
		assertThat(texto(obter("/api/docs/integracao", integracaoDoDono()))).isEqualTo("# Contrato\nlinha\n");
	}

	@Test
	void ca05_4_contrato_como_diretorio_da_409() {
		docComoPasta(CONTRATO);
		espera(obter("/api/docs/integracao", integracaoDoDono()), 409,
				"docs/" + CONTRATO + " não pôde ser lido: confira se é um arquivo e se há permissão de leitura");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/docs/integracao/../../.env", "/api/docs/integracao%2F..%2F..%2F.env", "/api/docs/..%2F.env",
			"/api/docs/integracao/x" })
	void ca05_4_path_traversal_na_integracao_nao_le_outro_arquivo(String rota) {
		escreverDoc(CONTRATO, TEXTO);
		assertThat(status(obter("/api/docs/integracao", integracaoDoDono()))).as("controle: a rota de verdade responde")
			.isEqualTo(200);
		var r = semCorpo("GET", rota, tokenDoDono());
		assertThat(status(r)).isIn(400, 403, 404, 405);
		assertThat(texto(r)).doesNotContain("WEBHOOK_SECRET").doesNotContain("JWT_SECRET");
	}

	@Test
	void ca05_4_a_leitura_do_contrato_nao_grava_auditoria() {
		escreverDoc(CONTRATO, TEXTO);
		assertThat(status(obter("/api/docs/integracao", integracaoDoDono()))).isEqualTo(200);
		obter("/api/docs/integracao", usuario("sem-nada"));
		assertThat(auditoriaTodas()).isEmpty();
	}
}
