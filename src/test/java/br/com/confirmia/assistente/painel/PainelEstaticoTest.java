package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.util.UriUtils;

import br.com.confirmia.assistente.nucleo.OraculoDa18b;
import br.com.confirmia.assistente.nucleo.OraculoDa18b.CaminhoSeguro;
import br.com.confirmia.assistente.nucleo.TesteBase;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;

/**
 * Spec 18b, D3: {@code GET /}, {@code GET /admin} e {@code GET /admin/**} (CA18.1 a CA18.7), com uma pasta {@code static/} sintetica
 * numa pasta temporaria ({@code assistente.painel.dir}) e os casos de {@code py:tests/painel/test_painel_api.py}. A paridade byte a
 * byte (D14, o {@code Content-Type} de woff2/ico/webmanifest, ETag) fica no script {@code scripts/paridade/paridade_painel_estatico.py}.
 *
 * <p>
 * Interface de producao esperada: {@code painel/PainelEstatico} com {@code static boolean caminhoRelativoSeguro(String)}.
 */
class PainelEstaticoTest extends TesteBase {

	private static final String INDICE = "<html>INDICE</html>";
	private static final String MSG_503 = "painel não buildado: rode npm run build em frontend/";
	/** A pasta de fora do painel: irmã de "static" (o "staticx" do Python), com o segredo que nunca pode vazar. */
	private static final Path RAIZ = criarRaiz();
	private static final Path PASTA = RAIZ.resolve("static");

	private static Path criarRaiz() {
		try {
			return Files.createTempDirectory("painel18b-");
		}
		catch (IOException erro) {
			throw new UncheckedIOException(erro);
		}
	}

	@DynamicPropertySource
	static void pastaDoPainel(DynamicPropertyRegistry registro) {
		registro.add("assistente.painel.dir", PASTA::toString);
	}

	@Autowired
	private WebhookDosNumeros webhook;

	@BeforeEach
	void semearAPasta() throws IOException {
		apagar(PASTA);
		apagar(RAIZ.resolve("staticx"));
		Files.createDirectories(PASTA.resolve("sub"));
		Files.createDirectories(RAIZ.resolve("staticx"));
		escrever(PASTA.resolve("index.html"), INDICE);
		escrever(PASTA.resolve("main-abc.js"), "console.log('js')");
		escrever(PASTA.resolve("sub/a.css"), "body{}");
		escrever(PASTA.resolve("icone.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"/>");
		escrever(PASTA.resolve("dados.json"), "{\"a\":1}");
		escrever(PASTA.resolve("main.js.map"), "{\"version\":3}");
		escrever(PASTA.resolve("sem-extensao"), "sem extensao");
		escrever(RAIZ.resolve("segredo.txt"), "SEGREDO-FORA");
		escrever(RAIZ.resolve("staticx/vizinho.txt"), "SEGREDO-VIZINHO");
	}

	private static void escrever(Path arquivo, String texto) throws IOException {
		Files.writeString(arquivo, texto, StandardCharsets.UTF_8);
	}

	private static void apagar(Path pasta) throws IOException {
		if (!Files.exists(pasta, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		try (Stream<Path> todos = Files.walk(pasta)) {
			for (Path p : todos.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(p);
			}
		}
	}

	// --- pedidos ---

	private record Resposta(int status, String tipo, String cache, String local, byte[] corpo, String comprimento) {
		String texto() {
			return new String(corpo, StandardCharsets.UTF_8);
		}
	}

	/** O caminho cru como string de path (o "?", o "%" e o "#" ficam literais: sao a travessia, nao a query). */
	private static URI uri(String caminho) {
		return URI.create("/admin/" + UriUtils.encodePath(caminho, StandardCharsets.UTF_8));
	}

	/** So o deep link "login?x=1" leva query de verdade: o que vem depois do primeiro "?" e a query. */
	private static URI uriComQuery(String caminho) {
		int q = caminho.indexOf('?');
		return q < 0 ? uri(caminho)
				: URI.create("/admin/" + UriUtils.encodePath(caminho.substring(0, q), StandardCharsets.UTF_8) + caminho.substring(q));
	}

	private Resposta pedir(HttpMethod metodo, URI uri) {
		MvcResult r;
		try {
			r = mvc.perform(MockMvcRequestBuilders.request(metodo, uri)).andReturn();
		}
		catch (Exception erro) {
			// o firewall estrito que recusa na frente do Spring MVC e 400 (D11 da spec 06): so conta que nunca e 500
			for (Throwable t = erro; t != null; t = t.getCause()) {
				if (t.getClass().getSimpleName().contains("RequestRejected")) {
					return new Resposta(400, null, null, null, new byte[0], null);
				}
			}
			throw new IllegalStateException(erro);
		}
		var h = r.getResponse();
		return new Resposta(h.getStatus(), h.getHeader("Content-Type"), h.getHeader("Cache-Control"), h.getHeader("Location"),
				h.getContentAsByteArray(), h.getHeader("Content-Length"));
	}

	private Resposta obterAdmin(String caminho) {
		return pedir(HttpMethod.GET, uri(caminho));
	}

	private static List<byte[]> conteudosDaPasta() throws IOException {
		var lista = new ArrayList<byte[]>();
		try (Stream<Path> todos = Files.walk(PASTA)) {
			for (Path p : todos.filter(Files::isRegularFile).toList()) {
				lista.add(Files.readAllBytes(p));
			}
		}
		return lista;
	}

	// --- CA18.1 ---

	@Test
	void ca18_1_get_raiz_sem_token_devolve_status_ok_json_e_nao_grava_auditoria() throws Exception {
		MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/")).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"ok\"}");
		assertThat(r.getResponse().getContentType()).isEqualTo("application/json");
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria").query(Long.class).single()).isZero();
	}

	// --- CA18.2 ---

	@Test
	void ca18_2_admin_sem_barra_redireciona_307_para_admin_barra() throws Exception {
		MvcResult r = mvc.perform(MockMvcRequestBuilders.get("/admin")).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(307);
		assertThat(r.getResponse().getHeader("Location")).isEqualTo("/admin/");
		assertThat(r.getResponse().getContentAsByteArray()).isEmpty();
	}

	// --- CA18.3 ---

	static Stream<String> deepLinks() {
		return Stream.of("", "agentes", "agentes/3", "conversas/5500000000010@s.whatsapp.net",
				"conversas/120363000000000001-1600000000@g.us", "login?x=1", "nao/existe.js", "index.html", "conversas/%40",
				"ação/🎉", "entrar", "entrar#passe=x");
	}

	@ParameterizedTest
	@MethodSource("deepLinks")
	void ca18_3_deep_link_devolve_o_index_sem_cache(String caminho) {
		Resposta r = pedir(HttpMethod.GET, uriComQuery(caminho));
		assertThat(r.status()).as(caminho).isEqualTo(200);
		assertThat(r.texto()).isEqualTo(INDICE);
		assertThat(r.cache()).isEqualTo("no-cache");
	}

	// --- CA18.4 ---

	static Stream<Arguments> arquivos() {
		return Stream.of(Arguments.of("main-abc.js", "console.log('js')", "text/javascript; charset=utf-8"),
				Arguments.of("sub/a.css", "body{}", "text/css; charset=utf-8"),
				Arguments.of("icone.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"/>", "image/svg+xml"),
				Arguments.of("dados.json", "{\"a\":1}", "application/json"),
				Arguments.of("main.js.map", "{\"version\":3}", "application/octet-stream"),
				Arguments.of("sem-extensao", "sem extensao", "application/octet-stream"));
	}

	@ParameterizedTest
	@MethodSource("arquivos")
	void ca18_4_arquivo_serve_o_conteudo_exato_com_content_type_e_length_do_python(String caminho, String conteudo, String tipo) {
		Resposta r = obterAdmin(caminho);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.texto()).isEqualTo(conteudo);
		assertThat(r.tipo()).isEqualTo(tipo);
		assertThat(r.comprimento()).isEqualTo(String.valueOf(conteudo.getBytes(StandardCharsets.UTF_8).length));
	}

	// --- CA18.5 ---

	@ParameterizedTest
	@ValueSource(strings = { "", "agentes", "main.js" })
	void ca18_5_pasta_sem_index_html_da_503_mesmo_com_outros_arquivos(String caminho) throws IOException {
		Files.delete(PASTA.resolve("index.html"));
		escrever(PASTA.resolve("main.js"), "x");
		Resposta r = obterAdmin(caminho);
		assertThat(r.status()).isEqualTo(503);
		assertThat(JSON.readTree(r.texto()).get("detail").asString()).isEqualTo(MSG_503);
		assertThat(JSON.readTree(r.texto()).size()).isEqualTo(1);
	}

	@Test
	void ca18_5_sem_a_pasta_o_painel_da_503() throws IOException {
		apagar(PASTA);
		for (String c : List.of("", "agentes", "main.js")) {
			Resposta r = obterAdmin(c);
			assertThat(r.status()).as(c).isEqualTo(503);
			assertThat(JSON.readTree(r.texto()).get("detail").asString()).isEqualTo(MSG_503);
		}
	}

	// --- CA18.6 ---

	static List<String> travessias() {
		return OraculoDa18b.travessias();
	}

	@ParameterizedTest
	@MethodSource("travessias")
	void ca18_6_travessia_nunca_vaza_nem_da_500_e_todo_200_e_arquivo_da_pasta(String caminho) throws IOException {
		Resposta r = obterAdmin(caminho);
		String corpo = r.texto();
		assertThat(corpo).doesNotContain("SEGREDO").doesNotContain("[fonts]").doesNotContain("root:");
		assertThat(r.status()).as(caminho).isIn(200, 400, 404, 405);
		if (r.status() == 200) {
			assertThat(conteudosDaPasta()).as("200 so com o conteudo de um arquivo da pasta").anyMatch(c -> java.util.Arrays.equals(c, r.corpo()));
		}
	}

	static List<CaminhoSeguro> caminhosDoPython() {
		return OraculoDa18b.caminhos();
	}

	@ParameterizedTest
	@MethodSource("caminhosDoPython")
	void ca18_6_caminho_relativo_seguro_sozinho_igual_ao_python(CaminhoSeguro caso) {
		assertThat(PainelEstatico.caminhoRelativoSeguro(caso.entrada())).isEqualTo(caso.seguro());
	}

	@Test
	void ca18_6_caminho_relativo_seguro_recusa_nulo_unc_drive_e_barra_invertida() {
		for (String ruim : List.of("", "/x", "\\x", "\\\\host\\share", "//host/share", "C:", "C:/x", "C:\\x", "a:b", "a\u0000b", ".", "..", "a/../b",
				"a//b", "a/", "a/./b")) {
			assertThat(PainelEstatico.caminhoRelativoSeguro(ruim)).as(ruim.replace("\u0000", "\\0")).isFalse();
		}
		for (String boa : List.of("main-abc.js", "sub/a.css", "ação/🎉", "a b/c d", "...")) {
			assertThat(PainelEstatico.caminhoRelativoSeguro(boa)).as(boa).isTrue();
		}
	}

	@Test
	void ca18_6_link_simbolico_para_fora_da_pasta_nao_e_seguido() throws IOException {
		try {
			Files.createSymbolicLink(PASTA.resolve("link.txt"), RAIZ.resolve("segredo.txt"));
			Files.createSymbolicLink(PASTA.resolve("linkdir"), RAIZ.resolve("staticx"));
		}
		catch (IOException | UnsupportedOperationException semPermissao) {
			assumeTrue(false, "sem permissão para criar link simbólico neste sistema: " + semPermissao);
		}
		for (String c : List.of("link.txt", "linkdir/vizinho.txt", "linkdir")) {
			Resposta r = obterAdmin(c);
			assertThat(r.texto()).as(c).doesNotContain("SEGREDO");
			assertThat(r.status()).as(c).isIn(200, 400, 404);
			if (r.status() == 200) {
				assertThat(r.texto()).as(c).isEqualTo(INDICE);
			}
		}
	}

	@Test
	void ca18_6_caminho_enorme_nao_da_500() {
		Resposta profundo = obterAdmin("a/".repeat(5000) + "x.js");
		assertThat(profundo.status()).isIn(200, 400, 414);
		if (profundo.status() == 200) {
			assertThat(profundo.texto()).isEqualTo(INDICE);
		}
		Resposta longo = obterAdmin("a".repeat(70_000));
		assertThat(longo.status()).isIn(200, 400, 414);
		if (longo.status() == 200) {
			assertThat(longo.texto()).isEqualTo(INDICE);
		}
	}

	// --- CA18.7 ---

	@ParameterizedTest
	@ValueSource(strings = { "POST", "PUT", "DELETE" })
	void ca18_7_metodos_de_escrita_no_arquivo_dao_405(String metodo) {
		assertThat(pedir(HttpMethod.valueOf(metodo), uri("main-abc.js")).status()).isEqualTo(405);
	}

	@Test
	void ca18_7_head_no_arquivo_da_405_como_o_python_que_so_registra_o_get() {
		// py:main.py:275 e 280: @app.get("/admin") e @app.get("/admin/{caminho:path}"); o Starlette nao responde HEAD ao que so tem GET
		assertThat(pedir(HttpMethod.HEAD, uri("main-abc.js")).status()).isEqualTo(405);
		assertThat(pedir(HttpMethod.HEAD, uri("")).status()).isEqualTo(405);
	}

	@Test
	void ca18_7_api_sem_token_continua_401_e_webhook_autenticado_continua_200_ok() throws Exception {
		MvcResult api = mvc.perform(MockMvcRequestBuilders.get("/api/agentes")).andReturn();
		assertThat(status(api)).isEqualTo(401);
		jdbc.sql("INSERT INTO numero (instancia, apelido, status, principal, ativo, criado_em) VALUES ('teste', 'Principal', "
				+ "'conectado', 1, 1, '2026-10-01T00:00:00')").update();
		MvcResult hook = mvc.perform(MockMvcRequestBuilders.post("/webhook/evolution/teste/" + webhook.token("teste"))
			.contentType("application/json").content("{}")).andReturn();
		assertThat(status(hook)).isEqualTo(200);
		assertThat(corpo(hook).toString()).isEqualTo("{\"ok\":true}");
	}

	@Test
	void ca18_7_as_tres_rotas_do_painel_nao_entram_no_catalogo_de_permissoes() {
		assertThat(obterAdmin("agentes").status()).as("/admin/** e publica: sem token nao da 401").isEqualTo(200);
	}
}
