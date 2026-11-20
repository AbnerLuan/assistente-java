package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA05.4 (D5): {@code GET /api/docs} serve o guia do perfil ({@code guia.md} no PESSOAL, {@code guia-atendimento.md} no
 * ATENDIMENTO) do diretório {@code assistente.docs.dir}, em {@code text/markdown; charset=utf-8}, com o BOM tirado e as
 * quebras de linha lidas como o {@code read_text} do Python (CRLF e CR viram LF). Arquivo ausente 404, não UTF-8 422,
 * diretório no lugar do arquivo 409, com os textos exatos. Portado de test_api_docs.py (34) e test_spec11_docs.py (23);
 * os {@code .md} são sintéticos num diretório temporário chamado {@code docs}.
 */
abstract class DocsBase extends BaseDePainel {

	private static final String PESSOAL = "# Guia pessoal\n\nTexto do dono.\n";
	private static final String ATENDIMENTO = "# Guia do atendimento\n\nTexto do gestor.\n";

	protected String conteudoDoPerfil() {
		return atendimento() ? ATENDIMENTO : PESSOAL;
	}

	protected String conteudoDoOutro() {
		return atendimento() ? PESSOAL : ATENDIMENTO;
	}

	protected String nomeDoOutro() {
		return atendimento() ? "guia.md" : "guia-atendimento.md";
	}

	protected String msg404() {
		return "Guia não encontrado: crie docs/" + nomeDoGuia() + " na raiz do projeto";
	}

	protected void escreverOsDois() {
		escreverDoc(nomeDoGuia(), conteudoDoPerfil());
		escreverDoc(nomeDoOutro(), conteudoDoOutro());
	}

	protected MvcResult docs() {
		return obter("/api/docs", tokenDoDono());
	}

	protected static String tipo(MvcResult r) {
		String t = r.getResponse().getContentType();
		return t == null ? "" : t.toLowerCase().replace(" ", "");
	}

	// --- o guia certo ---

	@Test
	void ca05_4_serve_o_guia_do_perfil_e_nunca_o_do_outro() {
		escreverOsDois();
		var r = docs();
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo(conteudoDoPerfil());
		assertThat(texto(r)).doesNotContain(conteudoDoOutro().strip().split("\n")[0]);
		// port: test_ca11_8_pessoal_serve_guia_md, test_ca11_8_atendimento_serve_guia_atendimento_md
	}

	@Test
	void ca05_4_content_type_markdown_utf8_com_um_charset_so() {
		escreverOsDois();
		var t = tipo(docs());
		assertThat(t).startsWith("text/markdown");
		assertThat(t).contains("charset=utf-8");
		assertThat(t.split("charset", -1)).as("um charset só").hasSize(2);
		assertThat(t).isEqualTo("text/markdown;charset=utf-8");
	}

	@Test
	void ca05_4_o_conteudo_e_os_bytes_do_arquivo_com_unicode_e_nul() {
		String texto = "# Guia de uso\n\nAção, coração, pão, ñ, ü, 日本語, emoji \uD83D\uDE00, RTL שלום, NUL A\u0000B, ESC \u001b[31m.\n";
		escreverDoc(nomeDoGuia(), texto);
		var r = docs();
		assertThat(status(r)).isEqualTo(200);
		assertThat(r.getResponse().getContentAsByteArray()).isEqualTo(texto.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	void ca05_4_arquivo_vazio_da_200_com_corpo_vazio() {
		escreverDoc(nomeDoGuia(), new byte[0]);
		var r = docs();
		assertThat(status(r)).isEqualTo(200);
		assertThat(r.getResponse().getContentAsByteArray()).isEmpty();
		assertThat(tipo(r)).startsWith("text/markdown");
	}

	@Test
	void ca05_4_vazio_no_perfil_nao_usa_o_outro_como_plano_b() {
		escreverDoc(nomeDoGuia(), new byte[0]);
		escreverDoc(nomeDoOutro(), conteudoDoOutro());
		var r = docs();
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEmpty();
	}

	@Test
	void ca05_4_arquivo_grande_de_6_mb_volta_inteiro() {
		String linha = "Linha com acento é ç ã e emoji \uD83D\uDE80\n";
		String texto = "# Grande\n\n" + linha.repeat(150_000);
		escreverDoc(nomeDoGuia(), texto);
		var r = docs();
		assertThat(status(r)).isEqualTo(200);
		assertThat(r.getResponse().getContentAsByteArray()).hasSize(texto.getBytes(StandardCharsets.UTF_8).length);
		assertThat(texto(r)).isEqualTo(texto);
	}

	@Test
	void ca05_4_o_arquivo_e_lido_a_cada_pedido_sem_reiniciar() {
		escreverDoc(nomeDoGuia(), "versão 1");
		assertThat(texto(docs())).isEqualTo("versão 1");
		escreverDoc(nomeDoGuia(), "versão 2");
		assertThat(texto(docs())).isEqualTo("versão 2");
	}

	// --- BOM e quebras de linha ---

	@Test
	void ca05_4_o_bom_e_tirado_e_o_titulo_continua_titulo() {
		escreverDoc(nomeDoGuia(), new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '#', ' ', 'T', (byte) 0xC3, (byte) 0xAD,
				't', 'u', 'l', 'o', '\n', '\n', 'T', 'e', 'x', 't', 'o', '.', '\n' });
		var r = docs();
		assertThat(status(r)).isEqualTo(200);
		assertThat(r.getResponse().getContentAsByteArray()[0]).isNotEqualTo((byte) 0xEF);
		assertThat(texto(r)).isEqualTo("# Título\n\nTexto.\n");
	}

	@Test
	void ca05_4_so_o_bom_vira_vazio() {
		escreverDoc(nomeDoGuia(), new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF });
		var r = docs();
		assertThat(status(r)).isEqualTo(200);
		assertThat(r.getResponse().getContentAsByteArray()).isEmpty();
	}

	@Test
	void ca05_4_so_um_bom_e_tirado_o_segundo_fica() {
		escreverDoc(nomeDoGuia(), "\uFEFF\uFEFFtexto");
		assertThat(texto(docs())).isEqualTo("\uFEFFtexto");
	}

	@Test
	void ca05_4_bom_no_meio_do_texto_fica() {
		escreverDoc(nomeDoGuia(), "a\uFEFFb");
		assertThat(texto(docs())).isEqualTo("a\uFEFFb");
	}

	@Test
	void ca05_4_crlf_e_cr_viram_lf_como_o_read_text_do_python() {
		escreverDoc(nomeDoGuia(), "# Título\r\n\r\nLinha 1\r\nLinha 2\r\n");
		assertThat(texto(docs())).isEqualTo("# Título\n\nLinha 1\nLinha 2\n");
		escreverDoc(nomeDoGuia(), "a\rb\r\nc\n\rd");
		assertThat(texto(docs())).isEqualTo("a\nb\nc\n\nd");
		// port: test_crlf_mesmo_conteudo
	}

	// --- erros ---

	@Test
	void ca05_4_arquivo_ausente_da_404_com_o_texto_exato_e_sem_caminho_absoluto() {
		escreverDoc(nomeDoOutro(), conteudoDoOutro()); // o outro existe: não vale como plano B
		var r = docs();
		espera(r, 404, msg404());
		assertThat(texto(r)).doesNotContain(DOCS.toString()).doesNotContain(DOCS.toString().replace('\\', '/'));
		assertThat(texto(r)).doesNotContain(conteudoDoOutro().strip().split("\n")[0]);
	}

	@Test
	void ca05_4_os_dois_ausentes_da_404_do_perfil() {
		espera(docs(), 404, msg404());
	}

	@Test
	void ca05_4_pasta_docs_inexistente_da_404() throws Exception {
		limparDocs();
		java.nio.file.Files.delete(DOCS);
		try {
			espera(docs(), 404, msg404());
		}
		finally {
			java.nio.file.Files.createDirectories(DOCS);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "latin1", "byte_solto" })
	void ca05_4_arquivo_que_nao_e_utf8_da_422_com_o_nome_do_arquivo_do_perfil(String como) {
		byte[] bytes = switch (como) {
			case "latin1" -> "# Guia\n\nAção e coração\n".getBytes(StandardCharsets.ISO_8859_1);
			default -> new byte[] { (byte) 0x23, (byte) 0x20, (byte) 0xFF, (byte) 0x0A };
		};
		escreverDoc(nomeDoGuia(), bytes);
		var r = docs();
		espera(r, 422, "docs/" + nomeDoGuia() + " não está em UTF-8: salve o arquivo como UTF-8");
		assertThat(texto(r)).doesNotContain(nomeDoOutro());
		// port: test_ca11_8_latin1_422_com_nome_do_arquivo_do_perfil
	}

	@Test
	void ca05_4_diretorio_no_lugar_do_arquivo_da_409_com_o_texto_exato_sem_caminho_absoluto() {
		docComoPasta("guia.md");
		docComoPasta("guia-atendimento.md");
		var r = docs();
		espera(r, 409, "docs/" + nomeDoGuia() + " não pôde ser lido: confira se é um arquivo e se há permissão de leitura");
		assertThat(texto(r)).doesNotContain(DOCS.toString());
		// port: test_ca11_8_pasta_no_lugar_do_guia_nao_vira_500
	}

	// --- autenticação, método, entrada ---

	@Test
	void ca05_4_sem_token_ou_token_ruim_da_401_sem_revelar_o_guia() {
		escreverOsDois();
		espera(obter("/api/docs", null), 401, AUSENTE);
		espera(obter("/api/docs", "lixo"), 401, INVALIDO);
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-5))), SEGREDO);
		espera(obter("/api/docs", expirado), 401, INVALIDO);
		String outroSegredo = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))),
				"outro-segredo-qualquer-com-mais-de-32-bytes");
		espera(obter("/api/docs", outroSegredo), 401, INVALIDO);
		// sem login não se descobre se o guia existe: a ausência também é 401
		limparDoc();
		espera(obter("/api/docs", null), 401, AUSENTE);
	}

	private void limparDoc() {
		try {
			limparDocs();
		}
		catch (java.io.IOException erro) {
			throw new java.io.UncheckedIOException(erro);
		}
	}

	@Test
	void ca05_4_qualquer_sessao_le_o_guia_inclusive_usuario_sem_permissoes() {
		escreverOsDois();
		var r = obter("/api/docs", usuario("sem-nada"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo(conteudoDoPerfil());
		assertThat(status(obter("/api/docs", usuario("so-logs", Map.of("logs", "ver"))))).isEqualTo(200);
	}

	@Test
	void ca05_4_usuario_inativo_da_401() {
		escreverOsDois();
		long id = criarUsuario("inativo", Map.of(), 1, 0, 0);
		assertThat(status(obter("/api/docs", tokenDoUsuario(id)))).isEqualTo(401);
	}

	@ParameterizedTest
	@ValueSource(strings = { "POST", "PUT", "PATCH", "DELETE" })
	void ca05_4_metodo_de_escrita_da_405_e_nao_altera_o_arquivo(String metodo) {
		escreverOsDois();
		byte[] antes = lerDoc(nomeDoGuia());
		var r = enviar(metodo, "/api/docs", tokenDoDono(), "# sobrescrito".getBytes(StandardCharsets.UTF_8), "text/markdown",
				null);
		assertThat(status(r)).isEqualTo(405);
		assertThat(lerDoc(nomeDoGuia())).isEqualTo(antes);
	}

	@Test
	void ca05_4_post_sem_token_nao_altera_o_arquivo() {
		escreverOsDois();
		byte[] antes = lerDoc(nomeDoGuia());
		var r = enviar("POST", "/api/docs", null, "x".getBytes(StandardCharsets.UTF_8), "text/plain", null);
		assertThat(status(r)).isIn(401, 405);
		assertThat(lerDoc(nomeDoGuia())).isEqualTo(antes);
	}

	@Test
	void ca05_4_query_e_cabecalho_nao_trocam_o_guia() {
		escreverOsDois();
		for (String[] q : new String[][] { { "perfil", "PESSOAL" }, { "perfil", "ATENDIMENTO" }, { "arquivo", "guia.md" },
				{ "guia", "../guia-atendimento.md" }, { "path", "../../.env" }, { "file", "/etc/passwd" },
				{ "arquivo", "C:\\Windows\\win.ini" } }) {
			var r = chamar(pedido("/api/docs", tokenDoDono(), q[0], q[1]));
			assertThat(status(r)).as(q[0] + "=" + q[1]).isEqualTo(200);
			assertThat(texto(r)).isEqualTo(conteudoDoPerfil());
		}
		for (String perfil : List.of("PESSOAL", "ATENDIMENTO")) {
			var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/docs")
				.header("Authorization", "Bearer " + tokenDoDono())
				.header("X-Perfil", perfil);
			assertThat(texto(chamar(b))).isEqualTo(conteudoDoPerfil());
		}
	}

	@Test
	void ca05_4_token_na_query_nao_autentica() {
		escreverOsDois();
		var r = chamar(pedido("/api/docs", null, "token", tokenDoDono(), "access_token", tokenDoDono()));
		assertThat(status(r)).isEqualTo(401);
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/docs/../main.py", "/api/docs/..%2f..%2fmain.py", "/api/docs/%2e%2e/%2e%2e/.env",
			"/api/docs/guia.md", "/api/docs/..%5c..%5cmain.py", "/api/docs/%5c..%5cmain.py", "/api/docs/guia-atendimento.md" })
	void ca05_4_path_traversal_sob_docs_nao_le_outro_arquivo(String caminho) {
		escreverOsDois();
		assertThat(status(docs())).as("controle: a rota de verdade responde").isEqualTo(200);
		var r = semCorpo("GET", caminho, tokenDoDono());
		assertThat(texto(r)).doesNotContain("import ").doesNotContain("ADMIN_PASSWORD").doesNotContain("JWT_SECRET");
		if (status(r) == 200) {
			assertThat(tipo(r)).startsWith("text/markdown");
			assertThat(texto(r)).isEqualTo(conteudoDoPerfil());
		}
		else {
			assertThat(status(r)).isIn(400, 401, 403, 404, 405);
		}
	}

	@Test
	void ca05_4_a_leitura_nao_grava_auditoria() {
		escreverOsDois();
		assertThat(status(docs())).isEqualTo(200);
		assertThat(status(obter("/api/docs", usuario("sem-nada")))).isEqualTo(200);
		obter("/api/docs", null);
		assertThat(auditoriaTodas()).isEmpty();
	}
}
