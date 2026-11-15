package br.com.confirmia.assistente.numeros;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Evolution administrativa simulada, um servidor HTTP de verdade no loopback (porta aleatória), no estilo da
 * EvolutionFalsa de tests/painel/test_spec03_numeros.py do Python. Só as rotas do recorte da spec 02
 * (fetchInstances, connectionState, logout, delete e webhook/set). Tudo o mais (/message/*, /chat/*, create,
 * connect...) é "estranho": responde 404 e fica registrado, e os testes conferem que a lista está vazia.
 *
 * <p>
 * Uma instância só para a JVM (a URL entra no contexto Spring por @DynamicPropertySource, e contextos diferentes
 * custam caro): cada teste chama {@link #zerar()}.
 *
 * <p>
 * Falhas por rota ({@link #falhar}): "500" (corpo que ecoa QR, hash, apikey e a URL do webhook), "nao_json"
 * (200 com HTML), "vazio" (200 sem corpo), "404", "403" (recusa comum), "licenca" (403 com LICENSE_REQUIRED),
 * "licenca200" (200 com LICENSE_REQUIRED), "licenca500", "inesperado" (formato errado) e "naoconectado404"
 * (logout 404 com "not connected") e "derrubar" (lê o pedido e fecha o socket sem status nem headers).
 * "silencio" (200 com Content-Length maior que o corpo, escreve parte e segura o socket até {@link #zerar()} ou 30 s).
 * {@link #portasDe} dá a porta TCP do cliente de cada pedido (para provar uma conexão nova por chamada). {@link #atrasar} faz a rota demorar antes de responder (timeout).
 * "Conexão recusada" é uma porta fechada: {@link #urlFechada()}.
 */
public final class EvolutionFalsa {

	public static final String CHAVE = "chave-evolution-falsa";
	public static final String HASH = "HASHSEGREDOdaINSTANCIA0123456789";

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static EvolutionFalsa unica;

	public static synchronized EvolutionFalsa compartilhada() {
		if (unica == null) {
			unica = new EvolutionFalsa();
		}
		return unica;
	}

	/** Só caracteres de base64: passa em qualquer filtro de data URL. */
	public static String qr(int n) {
		return String.format("iVBORw0KGgoQRSEGREDO%06dAAAA", n);
	}

	/** URL de uma porta em que ninguém escuta: conexão recusada. */
	public static String urlFechada() {
		try (var s = new ServerSocket(0, 1, loopback())) {
			return "http://127.0.0.1:" + s.getLocalPort();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static InetAddress loopback() throws IOException {
		return InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 });
	}

	public record Pedido(String metodo, String caminho, String consulta, Map<String, String> headers, String corpo) {

		public String header(String nome) {
			return headers.get(nome.toLowerCase());
		}

		public JsonNode json() {
			return JSON.readTree(corpo);
		}
	}

	private record Origem(String rota, int porta) {
	}

	public static final class Inst {

		public volatile String estado = "connecting";
		public volatile Object ownerJid;
		public volatile String token;
	}

	private final HttpServer servidor;
	private final String url;
	private final Map<String, Inst> instancias = new ConcurrentHashMap<>();
	private final Map<String, String> falhas = new ConcurrentHashMap<>();
	private final Map<String, Long> atrasos = new ConcurrentHashMap<>();
	private final Map<String, Consumer<Pedido>> aoReceber = new ConcurrentHashMap<>();
	private final Map<String, String> webhooks = new ConcurrentHashMap<>();
	private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
	private final List<Origem> origens = new CopyOnWriteArrayList<>();
	private final List<String> estranhas = new CopyOnWriteArrayList<>();
	private final List<String> semChave = new CopyOnWriteArrayList<>();
	private volatile Consumer<String> aoExcluir;
	private volatile boolean listaTudo;
	private volatile int epoca;

	private EvolutionFalsa() {
		try {
			servidor = HttpServer.create(new InetSocketAddress(loopback(), 0), 0);
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
		servidor.setExecutor(Executors.newCachedThreadPool(r -> {
			var t = new Thread(r, "evolution-falsa");
			t.setDaemon(true);
			return t;
		}));
		servidor.createContext("/", this::receber);
		servidor.start();
		url = "http://127.0.0.1:" + servidor.getAddress().getPort();
	}

	public String url() {
		return url;
	}

	// --- controle ---

	public void zerar() {
		epoca++;
		instancias.clear();
		falhas.clear();
		atrasos.clear();
		aoReceber.clear();
		webhooks.clear();
		pedidos.clear();
		origens.clear();
		estranhas.clear();
		semChave.clear();
		aoExcluir = null;
		listaTudo = false;
	}

	public Inst instancia(String nome, String estado, Object ownerJid) {
		var i = new Inst();
		i.estado = estado;
		i.ownerJid = ownerJid;
		i.token = "token-da-" + nome;
		instancias.put(nome, i);
		return i;
	}

	public Map<String, Inst> instancias() {
		return instancias;
	}

	public void falhar(String rota, String modo) {
		falhas.put(rota, modo);
	}

	public void atrasar(String rota, long milissegundos) {
		atrasos.put(rota, milissegundos);
	}

	/** Chamado na thread do servidor quando um pedido da rota chega, antes de ele ser tratado. */
	public void aoReceber(String rota, Consumer<Pedido> acao) {
		aoReceber.put(rota, acao);
	}

	/** Chamado depois de a instância sair da Evolution, antes da resposta do delete. */
	public void aoExcluir(Consumer<String> acao) {
		aoExcluir = acao;
	}

	/** O fetchInstances lista todas as instâncias, ignorando o filtro instanceName (versões antigas). */
	public void listarTudoNoFetch(boolean valor) {
		listaTudo = valor;
	}

	public List<Pedido> pedidos() {
		return new ArrayList<>(pedidos);
	}

	public List<Pedido> chamadas(String rota) {
		return pedidos.stream().filter(p -> rota.equals(rota(p.metodo(), p.caminho()))).toList();
	}

	/** As portas TCP de origem (do cliente) dos pedidos da rota, na ordem de chegada: uma conexão = uma porta. */
	public List<Integer> portasDe(String rota) {
		return origens.stream().filter(o -> rota.equals(o.rota())).map(Origem::porta).toList();
	}

	public List<String> estranhas() {
		return new ArrayList<>(estranhas);
	}

	public List<String> semChave() {
		return new ArrayList<>(semChave);
	}

	/** O corpo do último webhook/set da instância, ou null. */
	public JsonNode webhook(String instancia) {
		String corpo = webhooks.get(instancia);
		return corpo == null ? null : JSON.readTree(corpo);
	}

	// --- servidor ---

	static String rota(String metodo, String caminho) {
		if (metodo.equals("GET") && caminho.equals("/instance/fetchInstances")) {
			return "fetch";
		}
		if (metodo.equals("GET") && caminho.startsWith("/instance/connectionState/")) {
			return "state";
		}
		if (metodo.equals("DELETE") && caminho.startsWith("/instance/logout/")) {
			return "logout";
		}
		if (metodo.equals("DELETE") && caminho.startsWith("/instance/delete/")) {
			return "delete";
		}
		if (metodo.equals("POST") && caminho.startsWith("/webhook/set/")) {
			return "webhook";
		}
		return null;
	}

	private void receber(HttpExchange ex) throws IOException {
		try {
			tratar(ex);
		}
		catch (Throwable erro) {
			try {
				ex.sendResponseHeaders(500, -1);
			}
			catch (Throwable ignorado) {
				// o cliente já foi embora (timeout): nada a fazer
			}
		}
		finally {
			ex.close();
		}
	}

	private void tratar(HttpExchange ex) throws Exception {
		String corpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		var headers = new LinkedHashMap<String, String>();
		ex.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), v.getFirst()));
		String metodo = ex.getRequestMethod();
		String caminho = ex.getRequestURI().getPath();
		String consulta = ex.getRequestURI().getRawQuery();
		var pedido = new Pedido(metodo, caminho, consulta, headers, corpo);
		pedidos.add(pedido);
		origens.add(new Origem(rota(metodo, caminho), ex.getRemoteAddress().getPort()));

		String rota = rota(metodo, caminho);
		if (rota == null) {
			estranhas.add(metodo + " " + caminho);
			responder(ex, 404, "{\"erro\":\"rota desconhecida\"}", "application/json");
			return;
		}
		if (!CHAVE.equals(headers.get("apikey"))) {
			semChave.add(metodo + " " + caminho);
			responder(ex, 401, "{\"erro\":\"apikey\"}", "application/json");
			return;
		}
		var acao = aoReceber.get(rota);
		if (acao != null) {
			acao.accept(pedido);
		}
		int minhaEpoca = epoca;
		Long atraso = atrasos.get(rota);
		if (atraso != null && atraso > 0) {
			Thread.sleep(atraso);
			if (minhaEpoca != epoca) {
				return; // o teste que pediu isto já acabou (e o cliente já desistiu): não polui o seguinte
			}
		}
		String nome = caminho.substring(caminho.lastIndexOf('/') + 1);
		String modo = falhas.get(rota);
		if (modo != null) {
			falha(ex, rota, modo, corpo);
			return;
		}
		switch (rota) {
			case "fetch" -> {
				String alvo = parametro(consulta, "instanceName");
				var itens = new ArrayList<Map<String, Object>>();
				instancias.forEach((n, i) -> {
					if (listaTudo || n.equals(alvo)) {
						var item = new LinkedHashMap<String, Object>();
						item.put("name", n);
						item.put("ownerJid", i.ownerJid);
						item.put("connectionStatus", i.estado);
						item.put("token", i.token);
						itens.add(item);
					}
				});
				responder(ex, 200, JSON.writeValueAsString(itens), "application/json");
			}
			case "webhook" -> {
				webhooks.put(nome, corpo);
				responder(ex, 201, "{\"webhook\":{\"enabled\":true}}", "application/json");
			}
			default -> {
				var inst = instancias.get(nome);
				if (inst == null) {
					responder(ex, 404, "{\"response\":{\"message\":[\"The \\\"" + nome + "\\\" instance does not exist\"]}}",
							"application/json");
					return;
				}
				switch (rota) {
					case "state" -> responder(ex, 200,
							"{\"instance\":{\"instanceName\":\"" + nome + "\",\"state\":\"" + inst.estado + "\"}}",
							"application/json");
					case "logout" -> {
						if (!"open".equals(inst.estado)) {
							responder(ex, 400, "{\"response\":{\"message\":[\"The \\\"" + nome
									+ "\\\" instance is not connected\"]}}", "application/json");
						}
						else {
							inst.estado = "close";
							responder(ex, 200, "{\"status\":\"SUCCESS\"}", "application/json");
						}
					}
					default -> {
						instancias.remove(nome);
						var depois = aoExcluir;
						if (depois != null) {
							depois.accept(nome);
						}
						responder(ex, 200, "{\"status\":\"SUCCESS\"}", "application/json");
					}
				}
			}
		}
	}

	private void falha(HttpExchange ex, String rota, String modo, String corpoDoPedido) throws IOException {
		switch (modo) {
			case "500" -> {
				// o corpo do erro ecoa um QR, o hash, a apikey e a URL do webhook: nada disso pode ir para o log
				var eco = new LinkedHashMap<String, Object>();
				eco.put("erro", "interno");
				eco.put("base64", qr(999999));
				eco.put("hash", HASH);
				eco.put("apikey", CHAVE);
				eco.put("pedido", corpoDoPedido);
				responder(ex, 500, JSON.writeValueAsString(eco), "application/json");
			}
			case "derrubar" -> {
				// o pedido já foi lido por inteiro; fecha o socket sem status nem headers. No com.sun.net.httpserver,
				// ex.close() sem sendResponseHeaders fecha a conexão TCP, o que o cliente vê como EOF/reset sem resposta.
				ex.close();
			}
			case "silencio" -> {
				// "headers e silêncio": 200, Content-Length maior que o corpo, escreve só um pedaço e segura o socket
				// aberto até zerar() (fim do teste) ou ~30 s. Depois o receber() fecha o exchange (libera thread e socket).
				int minhaEpoca = epoca;
				byte[] parcial = "{\"instance\":".getBytes(StandardCharsets.UTF_8);
				ex.getResponseHeaders().add("Content-Type", "application/json");
				ex.sendResponseHeaders(200, 1024);
				ex.getResponseBody().write(parcial);
				ex.getResponseBody().flush();
				long limite = System.nanoTime() + 30_000_000_000L;
				try {
					while (minhaEpoca == epoca && System.nanoTime() < limite) {
						Thread.sleep(50);
					}
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
				}
			}
			case "nao_json" -> responder(ex, 200, "<html>bad gateway</html>", "text/html");
			case "vazio" -> responder(ex, 200, "", "application/json");
			case "404" -> responder(ex, 404, "{\"response\":{\"message\":[\"The instance does not exist\"]}}",
					"application/json");
			case "403" -> responder(ex, 403, "{\"status\":403,\"response\":{\"message\":[\"Forbidden\"]}}",
					"application/json");
			case "licenca" -> responder(ex, 403, "{\"status\":403,\"response\":{\"message\":[\"LICENSE_REQUIRED\"]}}",
					"application/json");
			case "licenca200" -> responder(ex, 200,
					"{\"instance\":{\"instanceName\":\"x\",\"state\":\"open\"},\"aviso\":\"LICENSE_REQUIRED\"}",
					"application/json");
			case "licenca500" -> responder(ex, 500, "{\"erro\":\"LICENSE_REQUIRED\"}", "application/json");
			case "naoconectado404" -> responder(ex, 404,
					"{\"response\":{\"message\":[\"The instance is Not Connected\"]}}", "application/json");
			case "inesperado" -> {
				switch (rota) {
					case "fetch" -> responder(ex, 200, "{\"instances\":\"x\"}", "application/json");
					case "state" -> responder(ex, 200, "{\"instance\":null}", "application/json");
					default -> responder(ex, 500, "[]", "application/json");
				}
			}
			default -> throw new IllegalStateException("modo de falha desconhecido: " + modo);
		}
	}

	private static void responder(HttpExchange ex, int status, String corpo, String tipo) throws IOException {
		byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().add("Content-Type", tipo);
		ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			ex.getResponseBody().write(bytes);
		}
	}

	private static String parametro(String consulta, String nome) {
		if (consulta == null) {
			return null;
		}
		for (String par : consulta.split("&")) {
			int i = par.indexOf('=');
			if (i > 0 && par.substring(0, i).equals(nome)) {
				return URLDecoder.decode(par.substring(i + 1), StandardCharsets.UTF_8);
			}
		}
		return null;
	}
}
