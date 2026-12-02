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

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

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
 *
 * <p>
 * Spec 08: tambem /message/sendText, /chat/sendPresence e /chat/getBase64FromMediaMessage, sempre no loopback. Nada sai
 * para o WhatsApp de verdade: cada pedido fica registrado ({@link #chamadas} "sendtext", "presence", "midia").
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
		return InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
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
	private volatile boolean fetchVazio;
	private volatile boolean qrNoConnect = true;
	private volatile boolean criarECair;
	private volatile String corpoDoConnect;
	private volatile String formatoToken = "token";
	private volatile Consumer<String> aoCriar;
	private final java.util.concurrent.atomic.AtomicInteger qrSeq = new java.util.concurrent.atomic.AtomicInteger();
	private final List<String> qrsEmitidos = new CopyOnWriteArrayList<>();
	private final List<String> tokensRecebidos = new CopyOnWriteArrayList<>();
	private volatile int epoca;
	// --- spec 08: sendText, sendPresence e getBase64FromMediaMessage ---
	private final java.util.concurrent.atomic.AtomicInteger botSeq = new java.util.concurrent.atomic.AtomicInteger();
	private final Map<String, java.util.concurrent.atomic.AtomicInteger> abertosPorDestino = new ConcurrentHashMap<>();
	private final Map<String, Integer> maximoPorDestino = new ConcurrentHashMap<>();
	private volatile AoEnviar antesDeResponder;
	private volatile String corpoDaMidia;
	private volatile String corpoDosGrupos;
	// --- spec 16: whatsappNumbers com roteiro e sendText com roteiro / modo "segura" (nada sai de verdade: tudo no loopback) ---
	private final java.util.Set<String> semWhatsapp = ConcurrentHashMap.newKeySet();
	private final Map<String, String> jidDoTelefone = new ConcurrentHashMap<>();
	private final java.util.concurrent.ConcurrentLinkedQueue<String> filaDoSendText = new java.util.concurrent.ConcurrentLinkedQueue<>();
	private final Map<String, String> modoDoSendTextPorDestino = new ConcurrentHashMap<>();
	private final List<Segura> seguras = new CopyOnWriteArrayList<>();
	private volatile String corpoDosNumeros;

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
		fetchVazio = false;
		qrNoConnect = true;
		corpoDoConnect = null;
		criarECair = false;
		formatoToken = "token";
		aoCriar = null;
		qrSeq.set(0);
		qrsEmitidos.clear();
		tokensRecebidos.clear();
		botSeq.set(0);
		abertosPorDestino.clear();
		maximoPorDestino.clear();
		antesDeResponder = null;
		corpoDaMidia = null;
		corpoDosGrupos = null;
		semWhatsapp.clear();
		jidDoTelefone.clear();
		filaDoSendText.clear();
		modoDoSendTextPorDestino.clear();
		corpoDosNumeros = null;
		seguras.forEach(Segura::soltar);
		seguras.clear();
	}

	// --- controle da spec 16 (envio em massa) ---

	/** Esses telefones (so digitos) nao tem WhatsApp: {@code exists:false} no whatsappNumbers. O padrao e todos terem, com jid = telefone@s.whatsapp.net. */
	public void semWhatsapp(String... telefones) {
		semWhatsapp.addAll(List.of(telefones));
	}

	/** O jid que o whatsappNumbers devolve para o telefone (o nono digito resolvido, por exemplo). */
	public void jidDoTelefone(String telefone, String jid) {
		jidDoTelefone.put(telefone, jid);
	}

	/** O corpo cru (2xx) do whatsappNumbers, para o parser (itens malformados, nao lista...). Null volta ao padrao. */
	public void corpoDosNumeros(String json) {
		corpoDosNumeros = json;
	}

	/**
	 * Roteiro do sendText, consumido em ordem, um por pedido, quando nao ha falhar("sendtext") nem modo por destino. Modos: "ok",
	 * "400" (recusado), "500" (incerto), "recusada" (fecha a conexao depois do pedido: incerto), "sem_key_id" (200 sem key.id: enviada, não incerta).
	 */
	public void roteiroDoSendText(String... modos) {
		filaDoSendText.addAll(List.of(modos));
	}

	/** Modo fixo do sendText para um destino (telefone ou jid; so conta a parte antes do @). Mesmos modos de {@link #roteiroDoSendText}. */
	public void sendTextDoDestino(String telefoneOuJid, String modo) {
		modoDoSendTextPorDestino.put(telefoneOuJid.replaceAll("@.*$", ""), modo);
	}

	/** Uma rota segurada: o pedido chega (fica registrado), o servidor espera {@link #soltar()}; o teste espera {@link #aguardarChegada()}. */
	public static final class Segura {

		private final java.util.concurrent.CountDownLatch chegou = new java.util.concurrent.CountDownLatch(1);
		private final java.util.concurrent.CountDownLatch soltou = new java.util.concurrent.CountDownLatch(1);
		private final java.util.concurrent.atomic.AtomicInteger chegadas = new java.util.concurrent.atomic.AtomicInteger();

		/** Espera o pedido chegar (teto de espera de 20 s, nunca o que faz o teste passar). */
		public boolean aguardarChegada() {
			try {
				return chegou.await(20, java.util.concurrent.TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				return false;
			}
		}

		public void soltar() {
			soltou.countDown();
		}

		public int chegadas() {
			return chegadas.get();
		}

		void prender() {
			chegadas.incrementAndGet();
			chegou.countDown();
			try {
				soltou.await(60, java.util.concurrent.TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/** Segura todo pedido da rota ("sendtext" ou "numeros") ate soltar: o modo "segura" da D17. zerar() solta tudo. */
	public Segura segurar(String rota) {
		var s = new Segura();
		seguras.add(s);
		aoReceber(rota, p -> s.prender());
		return s;
	}

	// --- controle da spec 08 (envio no WhatsApp: tudo no loopback, nada sai de verdade) ---

	/** Chamado na thread do servidor, com o sendText ja registrado, antes de responder; {@code idDaResposta} e o BOT<n> que sera devolvido. */
	@FunctionalInterface
	public interface AoEnviar {

		void antes(Pedido pedido, String idDaResposta) throws Exception;
	}

	public void antesDeResponderSendText(AoEnviar acao) {
		antesDeResponder = acao;
	}

	/** Tira a falha da rota (o proximo pedido volta a dar certo). */
	public void curar(String rota) {
		falhas.remove(rota);
	}

	/** O maior numero de sendText abertos ao mesmo tempo para o destino (campo "number"). */
	public int maxSimultaneoPara(String destino) {
		return maximoPorDestino.getOrDefault(destino, 0);
	}

	/** Os bytes que o getBase64FromMediaMessage devolve em {"base64": ...}. */
	public void midia(byte[] bytes) {
		corpoDaMidia = "{\"base64\":\"" + java.util.Base64.getEncoder().encodeToString(bytes) + "\"}";
	}

	/** O corpo JSON cru do getBase64FromMediaMessage (base64 com lixo, sem o campo, de tipo errado...). */
	public void corpoDaMidia(String json) {
		corpoDaMidia = json;
	}

	/** Spec 14: o corpo JSON cru do GET /group/fetchAllGroups/{instancia} (lista crua, {"groups": ...}, itens malformados...). */
	public void corpoDosGrupos(String json) {
		corpoDosGrupos = json;
	}

	// --- controle da spec 07 (create, connect, fetch sem filtro, formato do token) ---

	/** Depois de registrar a instancia, o create chama o callback (para trocar o token, abrir a instancia...). */
	public void aoCriar(Consumer<String> acao) {
		aoCriar = acao;
	}

	/** O create registra a instancia e derruba a conexao sem responder (timeout/queda depois de criar). */
	public void criarECair(boolean valor) {
		criarECair = valor;
	}

	/** O fetchInstances nunca lista nada (a instancia existe, mas o fetch nao a mostra). */
	public void fetchVazio(boolean valor) {
		fetchVazio = valor;
	}

	/** "token" (2.x), "hash" (texto) ou "hash_apikey" (1.x): como o fetch devolve o token da instancia. */
	public void formatoToken(String formato) {
		formatoToken = formato;
	}

	/** O corpo JSON cru que o connect devolve numa instancia nao aberta (QR malicioso ou de tipo errado). */
	public void corpoDoConnect(String json) {
		corpoDoConnect = json;
	}

	/** false: o connect responde sem QR (35c D5). */
	public void qrNoConnect(boolean valor) {
		qrNoConnect = valor;
	}

	/** Os QRs emitidos pelo create e pelo connect, na ordem (so o base64 puro). */
	public List<String> qrsEmitidos() {
		return new ArrayList<>(qrsEmitidos);
	}

	/** Os tokens recebidos no corpo do create, na ordem. */
	public List<String> tokensRecebidos() {
		return new ArrayList<>(tokensRecebidos);
	}

	private String novoQr() {
		String q = qr(qrSeq.incrementAndGet());
		qrsEmitidos.add(q);
		return q;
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

	public static String rota(String metodo, String caminho) {
		if (metodo.equals("GET") && caminho.equals("/instance/fetchInstances")) {
			return "fetch";
		}
		if (metodo.equals("GET") && caminho.startsWith("/instance/connectionState/")) {
			return "state";
		}
		if (metodo.equals("POST") && caminho.equals("/instance/create")) {
			return "create";
		}
		if (metodo.equals("GET") && caminho.startsWith("/instance/connect/")) {
			return "connect";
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
		if (metodo.equals("POST") && caminho.startsWith("/message/sendText/")) {
			return "sendtext";
		}
		if (metodo.equals("POST") && caminho.startsWith("/chat/sendPresence/")) {
			return "presence";
		}
		if (metodo.equals("POST") && caminho.startsWith("/chat/getBase64FromMediaMessage/")) {
			return "midia";
		}
		if (metodo.equals("GET") && caminho.startsWith("/group/fetchAllGroups/")) {
			return "grupos";
		}
		if (metodo.equals("POST") && caminho.startsWith("/chat/whatsappNumbers/")) {
			return "numeros";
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
			// lógica do teste que consulta o banco: no cliente do teste (spec F2a)
			ContextoDoCliente.executar(new IdDoCliente(PostgresDeTeste.CLIENTE_DO_TESTE), () -> acao.accept(pedido));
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
		if ("sendtext".equals(rota)) {
			sendText(ex, pedido, corpo, minhaEpoca);
			return;
		}
		if ("numeros".equals(rota)) {
			numeros(ex, corpo);
			return;
		}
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
					// sem o filtro instanceName, o fetch lista todas (como a Evolution); fetchVazio nunca lista
					if (!fetchVazio && (listaTudo || alvo == null || n.equals(alvo))) {
						var item = new LinkedHashMap<String, Object>();
						item.put("name", n);
						item.put("ownerJid", i.ownerJid);
						item.put("connectionStatus", i.estado);
						switch (formatoToken) {
							case "hash" -> item.put("hash", i.token);
							case "hash_apikey" -> item.put("hash", Map.of("apikey", i.token == null ? "" : i.token));
							default -> item.put("token", i.token);
						}
						itens.add(item);
					}
				});
				responder(ex, 200, JSON.writeValueAsString(itens), "application/json");
			}
			case "presence" -> responder(ex, 201, "{}", "application/json");
			case "grupos" -> responder(ex, 200, corpoDosGrupos != null ? corpoDosGrupos : "[]", "application/json");
			case "midia" -> responder(ex, 200,
					corpoDaMidia != null ? corpoDaMidia
							: "{\"base64\":\"" + java.util.Base64.getEncoder().encodeToString("audio-sintetico".getBytes(StandardCharsets.UTF_8))
									+ "\"}",
					"application/json");
			case "webhook" -> {
				webhooks.put(nome, corpo);
				responder(ex, 201, "{\"webhook\":{\"enabled\":true}}", "application/json");
			}
			case "create" -> criar(ex, corpo);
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
					case "connect" -> {
						if ("open".equals(inst.estado)) {
							responder(ex, 200, "{\"instance\":{\"instanceName\":\"" + nome + "\",\"state\":\"open\"}}",
									"application/json");
						}
						else {
							inst.estado = "connecting";
							if (corpoDoConnect != null) {
								responder(ex, 200, corpoDoConnect, "application/json");
							}
							else if (qrNoConnect) {
								responder(ex, 200, "{\"pairingCode\":null,\"code\":\"2@xyz\",\"base64\":\"data:image/png;base64,"
										+ novoQr() + "\",\"count\":1}", "application/json");
							}
							else {
								responder(ex, 200, "{\"pairingCode\":null,\"count\":0}", "application/json");
							}
						}
					}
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
							ContextoDoCliente.executar(new IdDoCliente(PostgresDeTeste.CLIENTE_DO_TESTE), () -> depois.accept(nome));
						}
						responder(ex, 200, "{\"status\":\"SUCCESS\"}", "application/json");
					}
				}
			}
		}
	}

	/**
	 * POST /message/sendText/{instancia}: registra o pedido (ja feito em tratar) e devolve {"key": {"id": "BOT<n>"}}.
	 * Modos de falhar("sendtext", ...): sem_key_id, key_vazio, key_numerico, nao_json, 400, 404, 302, 500, timeout (dorme 20 s) e
	 * recusada (fecha sem responder). Mede quantos sendText estao abertos ao mesmo tempo por destino.
	 */
	private void sendText(HttpExchange ex, Pedido pedido, String corpo, int minhaEpoca) throws Exception {
		String destino = "";
		try {
			destino = JSON.readTree(corpo).path("number").asString("");
		}
		catch (RuntimeException invalido) {
			// corpo que nao e JSON: sem destino
		}
		var contador = abertosPorDestino.computeIfAbsent(destino, d -> new java.util.concurrent.atomic.AtomicInteger());
		int abertos = contador.incrementAndGet();
		maximoPorDestino.merge(destino, abertos, Math::max);
		try {
			String id = "BOT" + botSeq.incrementAndGet();
			var gancho = antesDeResponder;
			if (gancho != null) {
				// O gancho é lógica do teste, que consulta o banco da aplicação: a thread do servidor falso roda no cliente do teste (spec F2a)
				ContextoDoCliente.executar(new IdDoCliente(PostgresDeTeste.CLIENTE_DO_TESTE), () -> {
					gancho.antes(pedido, id);
					return null;
				});
			}
			String modo = falhas.get("sendtext");
			if (modo == null) {
				modo = modoDoSendTextPorDestino.get(destino.replaceAll("@.*$", ""));
			}
			if (modo == null) {
				modo = filaDoSendText.poll();
			}
			if (modo == null || "ok".equals(modo)) {
				responder(ex, 201, "{\"key\":{\"id\":\"" + id + "\",\"fromMe\":true},\"status\":\"PENDING\"}", "application/json");
				return;
			}
			switch (modo) {
				case "sem_key_id" -> responder(ex, 201, "{\"status\":\"PENDING\"}", "application/json");
				case "key_vazio" -> responder(ex, 201, "{\"key\":{\"id\":\"\"}}", "application/json");
				case "key_numerico" -> responder(ex, 201, "{\"key\":{\"id\":12345}}", "application/json");
				case "nao_json" -> responder(ex, 200, "<html>bad gateway</html>", "text/html");
				case "400" -> responder(ex, 400, "{\"response\":{\"message\":[\"Bad Request\"]}}", "application/json");
				case "404" -> responder(ex, 404, "{\"response\":{\"message\":[\"The instance does not exist\"]}}", "application/json");
				case "302" -> {
					ex.getResponseHeaders().add("Location", "http://127.0.0.1:1/outro");
					ex.sendResponseHeaders(302, -1);
				}
				case "500" -> responder(ex, 500, "{\"erro\":\"interno\"}", "application/json");
				case "timeout" -> {
					long limite = System.nanoTime() + 20_000_000_000L;
					while (minhaEpoca == epoca && System.nanoTime() < limite) {
						Thread.sleep(50);
					}
				}
				case "recusada" -> ex.close();
				default -> throw new IllegalStateException("modo de falha do sendText desconhecido: " + modo);
			}
		}
		finally {
			contador.decrementAndGet();
		}
	}

	/**
	 * POST /chat/whatsappNumbers/{instancia}: {"numbers": [...]} devolve [{"exists", "jid", "number"}]. Padrao: todos tem WhatsApp, com jid
	 * telefone@s.whatsapp.net; semWhatsapp, jidDoTelefone e corpoDosNumeros ajustam. falhar("numeros", modo): "objeto" (200 que nao e lista),
	 * "string", "nulo", "numero", "400", "422" e os genericos (500, 404, nao_json, derrubar, 403, vazio).
	 */
	private void numeros(HttpExchange ex, String corpo) throws IOException {
		String modo = falhas.get("numeros");
		if (modo != null) {
			switch (modo) {
				case "objeto" -> responder(ex, 200, "{\"status\":\"error\",\"message\":\"x\"}", "application/json");
				case "string" -> responder(ex, 200, "\"ok\"", "application/json");
				case "nulo" -> responder(ex, 200, "null", "application/json");
				case "numero" -> responder(ex, 200, "5", "application/json");
				case "400" -> responder(ex, 400, "{\"response\":{\"message\":[\"Bad Request\"]}}", "application/json");
				case "422" -> responder(ex, 422, "{\"response\":{\"message\":[\"Unprocessable\"]}}", "application/json");
				default -> falha(ex, "numeros", modo, corpo);
			}
			return;
		}
		if (corpoDosNumeros != null) {
			responder(ex, 200, corpoDosNumeros, "application/json");
			return;
		}
		var itens = new ArrayList<Map<String, Object>>();
		for (var n : JSON.readTree(corpo).path("numbers")) {
			String tel = n.asString();
			var item = new LinkedHashMap<String, Object>();
			boolean existe = !semWhatsapp.contains(tel);
			item.put("exists", existe);
			item.put("jid", jidDoTelefone.getOrDefault(tel, tel + "@s.whatsapp.net"));
			item.put("number", tel);
			itens.add(item);
		}
		responder(ex, 200, JSON.writeValueAsString(itens), "application/json");
	}

	private void criar(HttpExchange ex, String corpo) throws IOException {
		var json = JSON.readTree(corpo);
		String nome = json.get("instanceName").asString();
		tokensRecebidos.add(json.path("token").asString());
		if (instancias.containsKey(nome)) {
			responder(ex, 403, "{\"status\":403,\"response\":{\"message\":[\"This name \\\"" + nome
					+ "\\\" is already in use.\"]}}", "application/json");
			return;
		}
		var inst = new Inst();
		inst.estado = "connecting";
		inst.token = json.path("token").asString();
		instancias.put(nome, inst);
		var depois = aoCriar;
		if (depois != null) {
			ContextoDoCliente.executar(new IdDoCliente(PostgresDeTeste.CLIENTE_DO_TESTE), () -> depois.accept(nome));
		}
		if (criarECair) {
			ex.close(); // criou, mas o cliente nao ve a resposta (timeout/queda)
			return;
		}
		responder(ex, 201, "{\"instance\":{\"instanceName\":\"" + nome + "\",\"status\":\"connecting\"},\"hash\":\""
				+ HASH + "\",\"qrcode\":{\"pairingCode\":null,\"code\":\"2@abc\",\"base64\":\"data:image/png;base64,"
				+ novoQr() + "\"}}", "application/json");
	}

	private void falha(HttpExchange ex, String rota, String modo, String corpoDoPedido) throws IOException {
		if ("create".equals(rota) && List.of("nao_json", "vazio", "inesperado").contains(modo)) {
			// 2xx com corpo estranho: a Evolution criou mesmo assim
			var json = JSON.readTree(corpoDoPedido);
			tokensRecebidos.add(json.path("token").asString());
			var inst = new Inst();
			inst.estado = "connecting";
			inst.token = json.path("token").asString();
			instancias.put(json.get("instanceName").asString(), inst);
			if ("inesperado".equals(modo)) {
				responder(ex, 201, "[\"x\"]", "application/json");
				return;
			}
		}
		if (modo.startsWith("emuso-")) {
			// 400, 403 ou 409 com "already in use" (emuso-caixa: 403 em maiusculas)
			String sufixo = modo.substring("emuso-".length());
			int codigo = sufixo.equals("caixa") ? 403 : Integer.parseInt(sufixo);
			String texto = sufixo.equals("caixa") ? "THIS NAME IS ALREADY IN USE" : "This name is already in use.";
			responder(ex, codigo, "{\"status\":" + codigo + ",\"response\":{\"message\":[\"" + texto + "\"]}}",
					"application/json");
			return;
		}
		if (modo.equals("timeout") || modo.equals("recusada")) {
			modo = "derrubar"; // sem esperar os 15 s do timeout real: o cliente ve a conexao cair, o mesmo ErroEvolution
		}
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
					case "connect" -> responder(ex, 200, "[\"base64\",1]", "application/json");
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
