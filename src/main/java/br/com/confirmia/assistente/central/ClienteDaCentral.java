package br.com.confirmia.assistente.central;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.rede.ResolvedorDeNomes;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.rede.UrlDoPython;
import br.com.confirmia.assistente.base.http.ClienteHttp;
import br.com.confirmia.assistente.base.http.NomesDeExcecaoHttpx;
import jakarta.annotation.PreDestroy;

/**
 * O cliente HTTP da Central (central.py:243-295): um pedido por chamada, sem retry, sem redirect e sem reaproveitar conexão, com o
 * mesmo prazo para conectar e para cada leitura. Cada desfecho vira o texto que o Python devolve ao modelo. No log vão só o
 * método, o rótulo (o endpoint sem valores), o status e o nome da exceção: nunca a URL, a query, o cabeçalho nem a mensagem da
 * exceção (que pode trazer o token).
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class ClienteDaCentral {

	static final String PREFIXO = "/api/v1/integracao";
	private static final Logger log = LoggerFactory.getLogger(ClienteDaCentral.class);
	/** O Python não tem teto; este protege a memória e conta como queda da conexão. */
	private static final int TETO_DO_CORPO = 64 * 1024 * 1024;
	private static final String NAO_REPITA = "não repita sem conferir: use central_resumo ou pergunte ao usuário.";

	/** A resposta: o corpo é um Map (ou List, só onde se aceita lista) lido como o {@code json.loads} do Python. */
	record Resposta(int status, Object corpo, Map<String, String> cabecalhos) {

		@SuppressWarnings("unchecked")
		Map<String, Object> mapa() {
			return (Map<String, Object>) corpo;
		}

		String cabecalho(String nome) {
			return cabecalhos.get(nome.toLowerCase(Locale.ROOT));
		}
	}

	private final ConfigDaCentral config;
	private final CloseableHttpClient http;

	ClienteDaCentral(ConfigDaCentral config, ResolvedorDeNomes resolvedor) {
		this.config = config;
		this.http = ClienteHttp.criar(config.timeout(), 1000, new DnsDoResolvedor(resolvedor));
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	/** O nome do host passa pelo {@link ResolvedorDeNomes} (nos testes, uma tabela: nenhuma consulta de DNS de verdade). */
	private record DnsDoResolvedor(ResolvedorDeNomes resolvedor) implements DnsResolver {

		@Override
		public InetAddress[] resolve(String host) throws UnknownHostException {
			List<String> ips;
			try {
				ips = resolvedor.resolver(host, 0);
			}
			catch (Exception naoResolve) {
				throw new UnknownHostException(host);
			}
			if (ips == null || ips.isEmpty()) {
				throw new UnknownHostException(host);
			}
			var enderecos = new ArrayList<InetAddress>();
			for (String ip : ips) {
				enderecos.add(InetAddress.getByName(ip));
			}
			return enderecos.toArray(InetAddress[]::new);
		}

		@Override
		public String resolveCanonicalHostname(String host) {
			return host;
		}
	}

	/** O que veio da rede, antes de ler o corpo: status, cabeçalhos (nomes em minúsculas) e os bytes. */
	private static final class Bruta {

		final int status;
		final byte[] bytes;
		final Map<String, String> cabecalhos;

		Bruta(int status, byte[] bytes, Map<String, String> cabecalhos) {
			this.status = status;
			this.bytes = bytes;
			this.cabecalhos = cabecalhos;
		}
	}

	/**
	 * Uma chamada. {@code corpo} é o objeto a mandar (null: sem corpo), {@code query} os parâmetros já validados, {@code chave}
	 * a Idempotency-Key e {@code acao} ("gravado", "desfeito") marca a chamada que muda dados: sem desfecho, o modelo é avisado
	 * de que pode ter acontecido.
	 */
	Resposta chamar(String metodo, String caminho, String rotulo, @Nullable Object corpo, @Nullable Map<String, String> query,
			@Nullable String chave, @Nullable String acao, boolean aceitaLista) {
		String talvez = acao != null ? "pode ter sido " + acao + "; " + NAO_REPITA : "";
		Bruta bruta;
		try {
			bruta = enviar(metodo, caminho, corpo, query, chave);
		}
		catch (Exception erro) {
			throw traduzirFalha(erro, metodo, rotulo, acao, talvez);
		}
		int status = bruta.status;
		log.info("Central {} {}: {}", metodo, rotulo, status);
		if (status >= 300 && status < 400) {
			// Não seguimos redirect: um 302 (http -> https, página de login) não é resposta da Central
			throw new ErroCentral("A Central respondeu com redirecionamento (HTTP " + status + "); nada foi feito. Confira CENTRAL_URL.");
		}
		return interpretar(bruta, aceitaLista, acao, talvez);
	}

	private Bruta enviar(String metodo, String caminho, @Nullable Object corpo, @Nullable Map<String, String> query,
			@Nullable String chave) throws IOException {
		var pedido = new HttpUriRequestBase(metodo, montarUri(caminho, query));
		pedido.setHeader("Authorization", "Bearer " + config.token());
		if (chave != null && !chave.isEmpty()) {
			pedido.setHeader("Idempotency-Key", chave);
		}
		if (corpo != null) {
			pedido.setEntity(new ByteArrayEntity(corpoEmBytes(corpo), ContentType.create("application/json")));
		}
		Map<String, String> cabecalhos = new HashMap<>();
		try (var resposta = http.executeOpen(null, pedido, null)) {
			int status = resposta.getCode();
			for (Header h : resposta.getHeaders()) {
				cabecalhos.putIfAbsent(h.getName().toLowerCase(Locale.ROOT), h.getValue());
			}
			byte[] bytes = new byte[0];
			if (resposta.getEntity() != null) {
				try (var conteudo = resposta.getEntity().getContent()) {
					bytes = conteudo.readNBytes(TETO_DO_CORPO + 1);
				}
				if (bytes.length > TETO_DO_CORPO) {
					throw new IOException("corpo acima do teto");
				}
			}
			return new Bruta(status, bytes, cabecalhos);
		}
	}

	/**
	 * Timeout, conexão recusada e queda viram o texto ao modelo; em chamada que muda dados, só "pode ter sido feito". No log vai só
	 * o nome da exceção: a mensagem pode trazer a URL e os cabeçalhos.
	 */
	private RuntimeException traduzirFalha(Exception erro, String metodo, String rotulo, @Nullable String acao, String talvez) {
		long segundos = config.timeout().toSeconds();
		String nome = erro instanceof PyValor.ErroDeCorpo corpoInvalido ? corpoInvalido.nomePython : NomesDeExcecaoHttpx.de(erro);
		if (nome.equals("ConnectTimeout") || nome.equals("ReadTimeout")) {
			log.warn("Central {} {}: sem resposta em {} s", metodo, rotulo, segundos);
			if (acao != null) {
				return new ErroIncerto("A Central não respondeu em " + segundos + " s: " + talvez);
			}
			return new ErroCentral("A Central não respondeu em " + segundos + " s. Tente de novo daqui a pouco.");
		}
		log.warn("Central {} {}: falha de conexão ({})", metodo, rotulo, nome);
		if (nome.equals("ConnectError")) {
			return new ErroCentral("Não consegui conectar à Central agora; nada foi enviado. Tente daqui a pouco.");
		}
		if (acao != null) {
			return new ErroIncerto("A conexão com a Central caiu no meio do pedido: " + talvez);
		}
		return new ErroCentral("Não consegui falar com a Central agora. Tente de novo daqui a pouco.");
	}

	/** Corpo ilegível com 2xx não confirma nada; 5xx em chamada que muda dados não diz se o pedido chegou a ser feito. */
	private static Resposta interpretar(Bruta bruta, boolean aceitaLista, @Nullable String acao, String talvez) {
		int status = bruta.status;
		Object lido = lerCorpo(bruta.bytes);
		if (aceitaLista && lido instanceof List<?> && status < 300) {
			return new Resposta(status, lido, bruta.cabecalhos);
		}
		if (!(lido instanceof Map<?, ?>)) {
			if (status < 300) {
				// 200 com HTML de manutenção ou corpo vazio não confirma nada
				if (acao != null) {
					throw new ErroIncerto("A Central devolveu uma resposta ilegível (HTTP " + status + "): " + talvez);
				}
				throw new ErroCentral("A Central devolveu uma resposta ilegível (HTTP " + status + ").");
			}
			lido = Map.of();
		}
		if (acao != null && status >= 500) {
			// Erro interno não diz se o pedido chegou a ser feito antes de falhar
			@SuppressWarnings("unchecked")
			var erro = (Map<String, Object>) lido;
			throw new ErroIncerto(TextoDoErro.de(erro, status) + " A Central falhou (HTTP " + status + "): " + talvez);
		}
		return new Resposta(status, lido, bruta.cabecalhos);
	}

	private URI montarUri(String caminho, @Nullable Map<String, String> query) {
		var url = new StringBuilder(config.url()).append(PREFIXO).append(caminho);
		if (query != null && !query.isEmpty()) {
			char separador = '?';
			for (var param : query.entrySet()) {
				url.append(separador).append(UrlDoPython.quotePlus(param.getKey())).append('=')
						.append(UrlDoPython.quotePlus(param.getValue()));
				separador = '&';
			}
		}
		return URI.create(url.toString());
	}

	/** O corpo como o httpx 0.28 o escreve: json.dumps compacto, ensure_ascii desligado, UTF-8. */
	private static byte[] corpoEmBytes(Object corpo) {
		String json = PyValor.dumps(corpo, false, ",", ":", false, false);
		if (PythonTexto.temSurrogateSolto(json)) {
			throw new PyValor.ErroDeCorpo("UnicodeEncodeError", "surrogates not allowed");
		}
		return json.getBytes(StandardCharsets.UTF_8);
	}

	/** O {@code r.json()}: o que não lê, ou é fundo demais, vale null (o ValueError do Python). */
	static Object lerCorpo(byte[] bytes) {
		try {
			return JsonDoPythonLido.ler(decodificar(bytes));
		}
		catch (RuntimeException | StackOverflowError | CharacterCodingException ilegivel) {
			return null;
		}
	}

	/** O {@code json.loads(bytes)} do Python: a codificação vem do {@code json.detect_encoding}. */
	static String decodificar(byte[] b) throws CharacterCodingException {
		Charset charset;
		int inicio = 0;
		if (comeca(b, 0xFF, 0xFE, 0, 0) || comeca(b, 0, 0, 0xFE, 0xFF)) {
			charset = Charset.forName("UTF-32");
		}
		else if (comeca(b, 0xFF, 0xFE) || comeca(b, 0xFE, 0xFF)) {
			charset = StandardCharsets.UTF_16;
		}
		else if (comeca(b, 0xEF, 0xBB, 0xBF)) {
			charset = StandardCharsets.UTF_8;
			inicio = 3;
		}
		else if (b.length >= 4 && b[0] == 0) {
			charset = b[1] != 0 ? StandardCharsets.UTF_16BE : Charset.forName("UTF-32BE");
		}
		else if (b.length >= 4 && b[1] == 0) {
			charset = b[2] != 0 || b[3] != 0 ? StandardCharsets.UTF_16LE : Charset.forName("UTF-32LE");
		}
		else if (b.length == 2 && b[0] == 0) {
			charset = StandardCharsets.UTF_16BE;
		}
		else if (b.length == 2 && b[1] == 0) {
			charset = StandardCharsets.UTF_16LE;
		}
		else {
			charset = StandardCharsets.UTF_8;
		}
		return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(b, inicio, b.length - inicio)).toString();
	}

	private static boolean comeca(byte[] b, int... prefixo) {
		if (b.length < prefixo.length) {
			return false;
		}
		for (int i = 0; i < prefixo.length; i++) {
			if ((b[i] & 0xFF) != prefixo[i]) {
				return false;
			}
		}
		return true;
	}
}
