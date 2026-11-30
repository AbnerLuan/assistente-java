package br.com.confirmia.assistente.painel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * GET /, GET /admin e GET /admin/** (py:main.py:253-295, spec 18b D3): o ping do healthcheck (só no PESSOAL; no ATENDIMENTO a raiz redireciona), o redirect e o build do Angular
 * lido do disco ({@code assistente.painel.dir}). Fora do catálogo de permissões: o interceptor só vigia /api/**.
 */
@RestController
final class PainelEstatico {

	private static final Pattern TITULO = Pattern.compile("<title>[^<]*</title>");
	private static final String TITULO_DA_MARCA = "Deu Retorno";
	/** O build do Angular escreve {@code <html lang="pt-BR" data-beasties-container>}: o atributo entra logo depois de {@code <html}, sejam quais forem os outros. */
	private static final String ABERTURA_HTML = "<html";
	/**
	 * Spec U5, U22: o perfil e o tema valem desde o primeiro desenho. O atributo diz o perfil sem esperar o /api/status; o script, que só roda com sessão guardada,
	 * repõe a paleta da equipe que o painel gravou na última visita (nunca no login nem no cadastro, que não têm token).
	 */
	private static final String SCRIPT_DO_TEMA = "<script>try{var t=localStorage.getItem('assistente.token'),p=localStorage.getItem('assistente.tema-da-equipe');"
			+ "if(t&&(p==='deu-retorno'||p==='deu-retorno-escuro'||p==='otimiza')&&JSON.parse(atob(t.split('.')[1].replace(/-/g,'+').replace(/_/g,'/'))).sub.indexOf('e:')===0)document.documentElement.setAttribute('data-tema',p)}catch(e){}</script>";
	private static final String SEM_BUILD = "painel não buildado: rode npm run build em frontend/";
	/**
	 * A tabela embutida do mimetypes do Python 3.13 (a imagem do Python não tem o mime.types do sistema); o que não está nela sai
	 * application/octet-stream, como no Starlette. Fixada pela paridade (D14): woff2 e .map, por exemplo, ficam fora, como lá.
	 */
	private static final Map<String, String> TIPOS = Map.ofEntries(Map.entry("html", "text/html"), Map.entry("js", "text/javascript"),
			Map.entry("mjs", "text/javascript"), Map.entry("css", "text/css"), Map.entry("svg", "image/svg+xml"),
			Map.entry("json", "application/json"), Map.entry("ico", "image/vnd.microsoft.icon"),
			Map.entry("webmanifest", "application/manifest+json"), Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"),
			Map.entry("jpeg", "image/jpeg"), Map.entry("gif", "image/gif"), Map.entry("webp", "image/webp"),
			Map.entry("avif", "image/avif"), Map.entry("txt", "text/plain"), Map.entry("xml", "text/xml"),
			Map.entry("csv", "text/csv"), Map.entry("wasm", "application/wasm"), Map.entry("pdf", "application/pdf"));

	private final Path pasta;
	private final Perfil perfil;

	PainelEstatico(@Value("${assistente.painel.dir:static}") String dir, Perfil perfil) {
		this.pasta = Path.of(dir).toAbsolutePath().normalize();
		this.perfil = perfil;
	}

	/** O caminho_relativo_seguro do Python (py:main.py:261-269), conferido só na string: sem drive, raiz, UNC, ".." ou segmento vazio. */
	static boolean caminhoRelativoSeguro(String caminho) {
		if (caminho.isEmpty() || caminho.startsWith("/") || caminho.indexOf('\\') >= 0 || caminho.indexOf(':') >= 0
				|| caminho.indexOf('\0') >= 0) {
			return false;
		}
		for (String segmento : caminho.split("/", -1)) {
			if (segmento.isEmpty() || segmento.equals(".") || segmento.equals("..")) {
				return false;
			}
		}
		return true;
	}

	/**
	 * No PESSOAL, o ping de sempre. No ATENDIMENTO (spec U3, D10) a raiz do domínio é a porta do app: 302 para {@code /admin/}; a saúde
	 * passou para {@code /saude} ({@link PortasDoAtendimento}).
	 */
	@GetMapping("/")
	ResponseEntity<byte[]> ping() {
		if (perfil.atendimento()) {
			return ResponseEntity.status(302).header(HttpHeaders.LOCATION, "/admin/").build();
		}
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8));
	}

	@GetMapping("/admin")
	ResponseEntity<Void> raiz() {
		return ResponseEntity.status(307).header(HttpHeaders.LOCATION, "/admin/").build();
	}

	@GetMapping("/admin/{*caminho}")
	ResponseEntity<byte[]> painel(@PathVariable String caminho) throws IOException {
		return servir(caminho.startsWith("/") ? caminho.substring(1) : caminho);
	}

	/** O Python só registra GET: o HEAD (que o Spring daria sozinho) é 405, como o Starlette (paridade, CA18.7). */
	@RequestMapping(path = {"/", "/admin", "/admin/{*caminho}"}, method = RequestMethod.HEAD)
	void semHead() throws HttpRequestMethodNotSupportedException {
		throw new HttpRequestMethodNotSupportedException("HEAD", List.of("GET"));
	}

	ResponseEntity<byte[]> servir(String caminho) throws IOException {
		Path indice = pasta.resolve("index.html");
		if (!Files.isRegularFile(indice)) {
			throw new ErroHttp(503, SEM_BUILD);
		}
		if (caminhoRelativoSeguro(caminho)) {
			try {
				// Segunda camada: o caminho real (segue links) tem de ficar dentro da pasta
				Path arquivo = pasta.resolve(caminho).toRealPath();
				if (!arquivo.equals(indice.toRealPath()) && arquivo.startsWith(pasta.toRealPath()) && Files.isRegularFile(arquivo)) {
					// O logo dos e-mails (spec L) não muda de nome: cache de 7 dias só nesse caminho; o resto segue sem cabeçalho (spec 18b)
					return resposta(arquivo, caminho.startsWith("marca/email/") ? "public, max-age=604800" : null);
				}
			}
			catch (IOException | InvalidPathException naoServe) {
				// cai no index
			}
		}
		// Qualquer outra rota é do router do Angular (deep link): sempre o index atual, nunca do cache
		return indiceDoPerfil(indice);
	}

	/**
	 * O index.html é um só para os dois perfis (o PESSOAL traz "Assistente - Painel"); no ATENDIMENTO o título de antes do Angular carregar é o da marca
	 * (spec Z, E9), senão a aba mostra "Assistente - Painel" por um instante a cada carregamento.
	 */
	private ResponseEntity<byte[]> indiceDoPerfil(Path indice) throws IOException {
		var resposta = resposta(indice, "no-cache");
		if (!perfil.atendimento() || resposta.getBody() == null) {
			return resposta;
		}
		String html = new String(resposta.getBody(), StandardCharsets.UTF_8);
		String trocado = TITULO.matcher(html).replaceFirst("<title>" + TITULO_DA_MARCA + "</title>");
		trocado = trocado.replaceFirst(ABERTURA_HTML, "<html data-perfil=\"ATENDIMENTO\"").replaceFirst("</head>",
				java.util.regex.Matcher.quoteReplacement(SCRIPT_DO_TEMA + "</head>"));
		return ResponseEntity.ok().headers(resposta.getHeaders()).body(trocado.getBytes(StandardCharsets.UTF_8));
	}

	private static ResponseEntity<byte[]> resposta(Path arquivo, @Nullable String cache) throws IOException {
		String nome = arquivo.getFileName().toString();
		int ponto = nome.lastIndexOf('.');
		String tipo = ponto < 0 ? "application/octet-stream"
				: TIPOS.getOrDefault(nome.substring(ponto + 1).toLowerCase(Locale.ROOT), "application/octet-stream");
		if (tipo.startsWith("text/")) {
			tipo += "; charset=utf-8";
		}
		var resposta = ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, tipo);
		if (cache != null) {
			resposta.header(HttpHeaders.CACHE_CONTROL, cache);
		}
		return resposta.body(Files.readAllBytes(arquivo));
	}
}
