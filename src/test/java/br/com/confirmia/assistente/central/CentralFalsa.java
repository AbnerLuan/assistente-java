package br.com.confirmia.assistente.central;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * A Central falsa da spec 11a (D15/CA11a.1): um servidor HTTP de verdade no loopback, em porta efêmera, feito de ServerSocket
 * (e não do HttpServer do JDK) porque os testes precisam de coisas que ele não deixa fazer: linha de status inválida, fechar a
 * conexão sem responder, cortar o corpo no meio, dormir antes de responder e devolver bytes crus.
 *
 * <p>
 * Registra, por pedido: método, alvo cru (caminho e query como chegaram, sem decodificar), cabeçalhos na ordem e os bytes do
 * corpo. Responde por roteiro (uma fila de {@link Resp}, consumida em ordem), depois pela regra dinâmica e por fim pelo
 * padrão, que imita a Central das fixtures do Python ({@code _resposta_padrao} do test_qa_central.py e {@code eco_do_caminho} do
 * spec16). Com {@link #simularRegistros(boolean)} ligado, simula a RN-91: replay com {@code Idempotent-Replay} e 409
 * {@code chave_reutilizada} com o {@code original}, o desfazer-último e o {@code jaDesfeito}.
 *
 * <p>
 * TRAVA ABSOLUTA: só escuta em 127.0.0.1. Uma instância por JVM ({@link #compartilhada()}); cada teste chama {@link #zerar()}.
 */
public final class CentralFalsa {

	public static final String TOKEN = "tok-sintetico-central-0001";
	public static final String PREFIXO = "/api/v1/integracao";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static CentralFalsa unica;

	public static synchronized CentralFalsa compartilhada() {
		if (unica == null) {
			unica = new CentralFalsa();
		}
		return unica;
	}

	/** Um pedido que chegou: o alvo é o da linha de requisição, cru. */
	public record Pedido(int ordem, String metodo, String alvo, Map<String, List<String>> cabecalhos, byte[] corpo) {

		/** O caminho cru (sem a query). */
		public String caminho() {
			int i = alvo.indexOf('?');
			return i < 0 ? alvo : alvo.substring(0, i);
		}

		/** A query crua, sem o "?" (vazia se não há). */
		public String query() {
			int i = alvo.indexOf('?');
			return i < 0 ? "" : alvo.substring(i + 1);
		}

		/** O primeiro valor do cabeçalho (nome sem diferenciar maiúsculas) ou null. */
		public String header(String nome) {
			var v = cabecalhos.get(nome.toLowerCase());
			return v == null || v.isEmpty() ? null : v.getFirst();
		}

		public boolean temHeader(String nome) {
			return cabecalhos.containsKey(nome.toLowerCase());
		}

		/** A Idempotency-Key ou null. */
		public String chave() {
			return header("idempotency-key");
		}

		public String texto() {
			return new String(corpo, StandardCharsets.UTF_8);
		}

		public JsonNode json() {
			return JSON.readTree(texto());
		}

		/** O caminho depois de {@code /api/v1/integracao}. */
		public String relativo() {
			String c = caminho();
			return c.startsWith(PREFIXO) ? c.substring(PREFIXO.length()) : c;
		}

		/** A query decodificada como o quote_plus do Python desfaz (+ vira espaço, %XX em UTF-8), na ordem em que chegou. */
		public Map<String, String> params() {
			var m = new LinkedHashMap<String, String>();
			if (query().isEmpty()) {
				return m;
			}
			for (String par : query().split("&")) {
				int i = par.indexOf('=');
				String k = i < 0 ? par : par.substring(0, i);
				String v = i < 0 ? "" : par.substring(i + 1);
				m.put(decodificar(k), decodificar(v));
			}
			return m;
		}
	}

	public enum Modo {
		NORMAL, FECHAR_SEM_RESPONDER, LINHA_DE_STATUS_INVALIDA, CORPO_CORTADO, SILENCIO
	}

	/** Uma resposta do roteiro. */
	public static final class Resp {

		final int status;
		final Map<String, String> cabecalhos = new LinkedHashMap<>();
		final byte[] corpo;
		final Modo modo;
		long dormirAntesMs;

		private Resp(int status, byte[] corpo, Modo modo) {
			this.status = status;
			this.corpo = corpo;
			this.modo = modo;
		}

		public static Resp json(int status, String json) {
			return bytes(status, "application/json", json.getBytes(StandardCharsets.UTF_8));
		}

		public static Resp json(int status, Object valor) {
			return json(status, JSON.writeValueAsString(valor));
		}

		public static Resp texto(int status, String texto) {
			return bytes(status, "text/plain; charset=utf-8", texto.getBytes(StandardCharsets.UTF_8));
		}

		public static Resp bytes(int status, String tipo, byte[] corpo) {
			var r = new Resp(status, corpo, Modo.NORMAL);
			if (tipo != null) {
				r.cabecalhos.put("Content-Type", tipo);
			}
			return r;
		}

		/** O corpo cru, com o Content-Type JSON (para corpo ilegível, BOM, UTF-16...). */
		public static Resp jsonCru(int status, byte[] corpo) {
			return bytes(status, "application/json", corpo);
		}

		public static Resp vazio(int status) {
			return new Resp(status, new byte[0], Modo.NORMAL);
		}

		/** Lê o pedido todo e fecha a conexão sem escrever nada. */
		public static Resp fechar() {
			return new Resp(0, new byte[0], Modo.FECHAR_SEM_RESPONDER);
		}

		/** Escreve lixo no lugar da linha de status (protocolo inválido) e fecha. */
		public static Resp lixo() {
			return new Resp(0, new byte[0], Modo.LINHA_DE_STATUS_INVALIDA);
		}

		/** Promete Content-Length 1000, manda 10 bytes e fecha. */
		public static Resp corpoCortado() {
			return new Resp(200, "{\"descricao\"".getBytes(StandardCharsets.UTF_8), Modo.CORPO_CORTADO);
		}

		/** Não responde nunca (até o teste acabar): o cliente estoura o timeout de leitura. */
		public static Resp silencio() {
			return new Resp(0, new byte[0], Modo.SILENCIO);
		}

		public Resp com(String cabecalho, String valor) {
			cabecalhos.put(cabecalho, valor);
			return this;
		}

		/** Dorme antes de responder (o cliente pode desistir antes). */
		public Resp aposDormir(long ms) {
			this.dormirAntesMs = ms;
			return this;
		}
	}

	private final ServerSocket servidor;
	private final String url;
	private final ExecutorService trabalhadores;
	private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
	private final ConcurrentLinkedDeque<Resp> roteiro = new ConcurrentLinkedDeque<>();
	private volatile Function<Pedido, Resp> regra;
	private volatile boolean simular;
	private volatile int epoca;
	private final Object estado = new Object();
	/** chave -> [assinatura do corpo, JSON da resposta original] */
	private final Map<String, String[]> porChave = new HashMap<>();
	/** registros ativos, do mais antigo ao mais novo: [chave, descricao] */
	private final List<String[]> ativos = new ArrayList<>();
	private final List<String[]> desfeitos = new ArrayList<>();
	private int contador;

	private CentralFalsa() {
		try {
			servidor = new ServerSocket(0, 200, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
		url = "http://127.0.0.1:" + servidor.getLocalPort();
		trabalhadores = Executors.newCachedThreadPool(r -> {
			var t = new Thread(Propaga.run(r), "central-falsa");
			t.setDaemon(true);
			return t;
		});
		var aceitar = new Thread(Propaga.run(this::aceitar), "central-falsa-aceita");
		aceitar.setDaemon(true);
		aceitar.start();
	}

	/** {@code http://127.0.0.1:<porta>}, sem barra no fim. */
	public String url() {
		return url;
	}

	public int porta() {
		return servidor.getLocalPort();
	}

	/** URL (sem caminho) de uma porta em que ninguém escuta: conexão recusada. */
	public static String urlFechada() {
		try (var s = new ServerSocket(0, 1, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
			return "http://127.0.0.1:" + s.getLocalPort();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	public void zerar() {
		epoca++;
		pedidos.clear();
		roteiro.clear();
		regra = null;
		simular = false;
		synchronized (estado) {
			porChave.clear();
			ativos.clear();
			desfeitos.clear();
			contador = 0;
		}
	}

	/** Respostas consumidas em ordem, uma por pedido; depois delas vale a regra e por fim o padrão. */
	public void roteiro(Resp... respostas) {
		roteiro.addAll(List.of(respostas));
	}

	/** Regra dinâmica (pode bloquear, p.ex. num latch); devolve null para cair no padrão. */
	public void regra(Function<Pedido, Resp> nova) {
		regra = nova;
	}

	/** Liga a RN-91 e o desfazer: replay, 409 chave_reutilizada com original, desfazer-último e jaDesfeito. */
	public void simularRegistros(boolean ligado) {
		simular = ligado;
	}

	public List<Pedido> pedidos() {
		return new ArrayList<>(pedidos);
	}

	/** Os pedidos de um método cujo caminho termina com o sufixo. */
	public List<Pedido> pedidos(String metodo, String sufixoDoCaminho) {
		return pedidos().stream().filter(p -> p.metodo().equals(metodo) && p.caminho().endsWith(sufixoDoCaminho)).toList();
	}

	/** A Idempotency-Key de cada pedido, na ordem (null onde não veio). */
	public List<String> chaves() {
		var l = new ArrayList<String>();
		pedidos().forEach(p -> l.add(p.chave()));
		return l;
	}

	/** Só as chaves que vieram (as escritas). */
	public List<String> chavesDasEscritas() {
		return chaves().stream().filter(k -> k != null).toList();
	}

	public List<Pedido> desfazeresUltimo() {
		return pedidos("POST", "/desfazer-ultimo");
	}

	public boolean aguardarPedidos(int n, int segundos) {
		long limite = System.nanoTime() + segundos * 1_000_000_000L;
		while (System.nanoTime() < limite) {
			if (pedidos.size() >= n) {
				return true;
			}
			try {
				Thread.sleep(5);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return pedidos.size() >= n;
	}

	// --- servidor ---

	private void aceitar() {
		while (!servidor.isClosed()) {
			try {
				Socket s = servidor.accept();
				trabalhadores.execute(() -> atender(s));
			}
			catch (IOException erro) {
				return;
			}
		}
	}

	private void atender(Socket socket) {
		int minhaEpoca = epoca;
		try (socket) {
			socket.setSoTimeout(30_000);
			InputStream in = socket.getInputStream();
			Pedido pedido = ler(in);
			if (pedido == null) {
				return;
			}
			pedidos.add(pedido);
			Resp resp = escolher(pedido);
			if (resp.dormirAntesMs > 0) {
				dormir(resp.dormirAntesMs, minhaEpoca);
			}
			if (minhaEpoca != epoca) {
				return; // o teste que provocou isto já acabou
			}
			OutputStream out = socket.getOutputStream();
			switch (resp.modo) {
				case FECHAR_SEM_RESPONDER -> {
					// só fecha
				}
				case LINHA_DE_STATUS_INVALIDA -> {
					out.write("ISTO-NAO-E-HTTP \u0001\u0002\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
					out.flush();
				}
				case SILENCIO -> dormir(30_000, minhaEpoca);
				case CORPO_CORTADO -> {
					out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 1000\r\nConnection: close\r\n\r\n")
							.getBytes(StandardCharsets.ISO_8859_1));
					out.write(resp.corpo);
					out.flush();
				}
				case NORMAL -> escrever(out, resp);
			}
		}
		catch (IOException | RuntimeException ignorado) {
			// o cliente foi embora (timeout) ou o teste acabou
		}
	}

	private static void dormir(long ms, int epocaInicial) {
		CentralFalsa f = unica;
		long limite = System.nanoTime() + ms * 1_000_000L;
		try {
			while (System.nanoTime() < limite && f.epoca == epocaInicial) {
				Thread.sleep(Math.min(20, Math.max(1, (limite - System.nanoTime()) / 1_000_000L)));
			}
		}
		catch (InterruptedException erro) {
			Thread.currentThread().interrupt();
		}
	}

	private static void escrever(OutputStream out, Resp r) throws IOException {
		var b = new ByteArrayOutputStream();
		b.write(("HTTP/1.1 " + r.status + " " + motivo(r.status) + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
		for (var e : r.cabecalhos.entrySet()) {
			b.write((e.getKey() + ": " + e.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
		}
		b.write(("Content-Length: " + r.corpo.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
		b.write(r.corpo);
		out.write(b.toByteArray());
		out.flush();
	}

	private static String motivo(int status) {
		return switch (status) {
			case 200 -> "OK";
			case 301 -> "Moved Permanently";
			case 302 -> "Found";
			case 307 -> "Temporary Redirect";
			case 401 -> "Unauthorized";
			case 404 -> "Not Found";
			case 409 -> "Conflict";
			case 422 -> "Unprocessable Entity";
			case 429 -> "Too Many Requests";
			case 500 -> "Internal Server Error";
			case 502 -> "Bad Gateway";
			case 503 -> "Service Unavailable";
			default -> "Status";
		};
	}

	private Pedido ler(InputStream in) throws IOException {
		String linha = linha(in);
		if (linha == null || linha.isEmpty()) {
			return null;
		}
		String[] partes = linha.split(" ");
		if (partes.length < 2) {
			return null;
		}
		var cabecalhos = new LinkedHashMap<String, List<String>>();
		String l;
		while ((l = linha(in)) != null && !l.isEmpty()) {
			int i = l.indexOf(':');
			if (i > 0) {
				cabecalhos.computeIfAbsent(l.substring(0, i).trim().toLowerCase(), k -> new ArrayList<>()).add(l.substring(i + 1).trim());
			}
		}
		byte[] corpo = new byte[0];
		var cl = cabecalhos.get("content-length");
		var te = cabecalhos.get("transfer-encoding");
		if (cl != null) {
			corpo = in.readNBytes(Integer.parseInt(cl.getFirst()));
		}
		else if (te != null && te.getFirst().toLowerCase().contains("chunked")) {
			var b = new ByteArrayOutputStream();
			while (true) {
				String tam = linha(in);
				if (tam == null) {
					break;
				}
				int n = Integer.parseInt(tam.split(";")[0].trim(), 16);
				if (n == 0) {
					linha(in);
					break;
				}
				b.write(in.readNBytes(n));
				linha(in);
			}
			corpo = b.toByteArray();
		}
		return new Pedido(pedidos.size() + 1, partes[0], partes[1], cabecalhos, corpo);
	}

	private static String linha(InputStream in) throws IOException {
		var b = new ByteArrayOutputStream();
		int c;
		while ((c = in.read()) >= 0) {
			if (c == '\n') {
				break;
			}
			if (c != '\r') {
				b.write(c);
			}
		}
		if (c < 0 && b.size() == 0) {
			return null;
		}
		return b.toString(StandardCharsets.ISO_8859_1);
	}

	private Resp escolher(Pedido p) {
		Resp r = roteiro.pollFirst();
		if (r == null && regra != null) {
			var daRegra = regra;
			r = br.com.confirmia.assistente.base.cliente.ContextoDoCliente.executar(new br.com.confirmia.assistente.base.cliente.IdDoCliente(1),
					() -> daRegra.apply(p));
		}
		if (r == null) {
			r = padrao(p);
		}
		return r;
	}

	// --- a Central de mentira ---

	private Resp padrao(Pedido p) {
		String rel = p.relativo();
		String m = p.metodo();
		if (m.equals("GET")) {
			return switch (rel) {
				case "/resumo" -> Resp.json(200, Map.of("texto", "Resumo: saldo R$ 10,00"));
				case "/catalogo" -> Resp.json(200, Map.of("categorias", List.of(Map.of("nome", "Mercado", "tipo", "DESPESA"))));
				case "/carteira" -> Resp.json(200, Map.of("texto", "Carteira ok", "patrimonio", 1000.0));
				default -> eco(p);
			};
		}
		if (m.equals("DELETE") && rel.startsWith("/registros/")) {
			return simular ? desfazerPorChave(decodificar(rel.substring("/registros/".length())))
					: Resp.json(200, Map.of("descricao", "Despesa desfeita", "jaDesfeito", false));
		}
		if (m.equals("POST") && rel.equals("/desfazer-ultimo")) {
			return simular ? desfazerUltimo() : Resp.json(200, Map.of("descricao", "Despesa desfeita", "jaDesfeito", false));
		}
		// spec 11c (D4): PUT, PATCH e DELETE em caminhos com id respondem como o POST (gravam, com chave e replay)
		if (m.equals("POST") || m.equals("PUT") || m.equals("PATCH") || m.equals("DELETE")) {
			return simular ? escritaSimulada(p) : escritaSimples(p);
		}
		return Resp.json(404, Map.of("erro", "nao_encontrado", "mensagem", "Rota inexistente."));
	}

	/** O eco do spec16: texto, caminho (decodificado), query decodificada e um total. */
	private static Resp eco(Pedido p) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("texto", "Texto de " + decodificar(p.caminho()));
		corpo.put("caminho", decodificar(p.caminho()));
		corpo.put("query", p.params());
		corpo.put("total", 1234.5);
		return Resp.json(200, corpo);
	}

	private Resp escritaSimples(Pedido p) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("descricao", "Despesa R$ 45,90 em Mercado");
		corpo.put("chave", p.chave());
		return Resp.json(200, corpo);
	}

	private Resp escritaSimulada(Pedido p) {
		String chave = p.chave();
		String assinatura = sha(p.metodo() + " " + p.alvo() + "|" + p.texto());
		synchronized (estado) {
			String[] anterior = chave == null ? null : porChave.get(chave);
			if (anterior != null) {
				if (anterior[0].equals(assinatura)) {
					return Resp.json(200, anterior[1]).com("Idempotent-Replay", "true");
				}
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("erro", "chave_reutilizada");
				corpo.put("mensagem", "A chave já foi usada com outro corpo.");
				corpo.put("original", JSON.readTree(anterior[1]));
				return Resp.json(409, corpo);
			}
			contador++;
			String descricao = "Registro " + contador + " de " + p.relativo();
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("id", contador);
			corpo.put("descricao", descricao);
			corpo.put("chave", chave);
			String json = JSON.writeValueAsString(corpo);
			if (chave != null) {
				porChave.put(chave, new String[]{assinatura, json});
				ativos.add(new String[]{chave, descricao});
			}
			return Resp.json(200, json);
		}
	}

	private Resp desfazerUltimo() {
		synchronized (estado) {
			if (ativos.isEmpty()) {
				return Resp.json(422, Map.of("erro", "regra_negocio", "mensagem", "Nada a desfazer.", "codigo", "NADA_A_DESFAZER"));
			}
			String[] r = ativos.removeLast();
			desfeitos.add(r);
			return Resp.json(200, Map.of("descricao", r[1], "jaDesfeito", false));
		}
	}

	private Resp desfazerPorChave(String chave) {
		synchronized (estado) {
			for (var it = ativos.iterator(); it.hasNext();) {
				String[] r = it.next();
				if (r[0].equals(chave)) {
					it.remove();
					desfeitos.add(r);
					return Resp.json(200, Map.of("descricao", r[1], "jaDesfeito", false));
				}
			}
			for (String[] r : desfeitos) {
				if (r[0].equals(chave)) {
					return Resp.json(200, Map.of("descricao", r[1], "jaDesfeito", true));
				}
			}
			return Resp.json(404, Map.of("erro", "registro_inexistente", "mensagem", "Registro não encontrado."));
		}
	}

	private static String sha(String s) {
		try {
			var d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
			var sb = new StringBuilder();
			for (byte b : d) {
				sb.append(String.format("%02x", b));
			}
			return sb.toString();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** O unquote_plus do Python (UTF-8, + vira espaço). */
	public static String decodificar(String s) {
		var b = new ByteArrayOutputStream();
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '+') {
				b.write(' ');
			}
			else if (c == '%' && i + 2 < s.length() + 0 && Character.digit(s.charAt(i + 1), 16) >= 0
					&& Character.digit(s.charAt(i + 2), 16) >= 0) {
				b.write(Integer.parseInt(s.substring(i + 1, i + 3), 16));
				i += 2;
			}
			else {
				byte[] bytes = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
				if (Character.isHighSurrogate(c) && i + 1 < s.length()) {
					bytes = s.substring(i, i + 2).getBytes(StandardCharsets.UTF_8);
					i++;
				}
				b.writeBytes(bytes);
			}
		}
		return b.toString(StandardCharsets.UTF_8);
	}
}
