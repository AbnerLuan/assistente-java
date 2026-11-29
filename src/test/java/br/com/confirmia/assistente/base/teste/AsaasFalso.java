package br.com.confirmia.assistente.base.teste;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Um Asaas falso no loopback (spec A, "Testes exigidos"): guarda clientes, assinaturas e cobranças na memória, confere {@code access_token} e {@code User-Agent}, conta os pedidos e pode
 * ser mandado falhar ({@code 401}, {@code 400} com {@code errors}, {@code 500}, demora). Nenhum pedido sai da máquina: a porta é efêmera de 127.0.0.1. Tudo sintético (ids
 * {@code cus_teste_*}, {@code sub_teste_*}, {@code pay_teste_*}).
 */
public final class AsaasFalso implements AutoCloseable {

	public static final String CHAVE = "$aact_hmlg_chave_sintetica_dos_testes_0001";
	public static final String USER_AGENT = "DeuRetorno/1";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** Um pedido que o falso recebeu. */
	public record Pedido(String metodo, String caminho, String consulta, Map<String, String> cabecalhos, String corpo) {

		public JsonNode json() {
			return JSON.readTree(corpo);
		}
	}

	private final HttpServer servidor;
	private final Map<String, Map<String, Object>> clientes = new ConcurrentHashMap<>();
	private final Map<String, Map<String, Object>> assinaturas = new ConcurrentHashMap<>();
	private final Map<String, Map<String, Object>> cobrancas = new ConcurrentHashMap<>();
	private final List<Pedido> pedidos = new CopyOnWriteArrayList<>();
	private final AtomicInteger sequencia = new AtomicInteger();
	private volatile int statusFixo;
	private volatile String corpoFixo = "";
	private volatile long demoraDeTodos;
	private final Map<String, Long> demoraDepoisDeProcessar = new ConcurrentHashMap<>();
	private final Map<String, Integer> falhasPorRota = new ConcurrentHashMap<>();
	private volatile CountDownLatch trinco;

	public AsaasFalso() {
		try {
			servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			servidor.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> {
				var t = new Thread(r, "asaas-falso");
				t.setDaemon(true);
				return t;
			}));
			servidor.createContext("/v3", this::tratar);
			servidor.start();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** A URL base da API falsa ({@code .../v3}). */
	public String urlBase() {
		return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/v3";
	}

	@Override
	public void close() {
		servidor.stop(0);
	}

	/** Zera tudo: dados, pedidos e modos de falha. */
	public void reiniciar() {
		clientes.clear();
		assinaturas.clear();
		cobrancas.clear();
		pedidos.clear();
		statusFixo = 0;
		corpoFixo = "";
		demoraDeTodos = 0;
		demoraDepoisDeProcessar.clear();
		falhasPorRota.clear();
		trinco = null;
		sequencia.set(0);
	}

	// --- o que o teste manda o falso fazer ---

	/** Todo pedido responde com este status e este corpo (JSON), sem processar. {@code 0} desliga. */
	public void responderSempreCom(int status, String corpo) {
		this.statusFixo = status;
		this.corpoFixo = corpo;
	}

	public void demorarTudo(long milissegundos) {
		this.demoraDeTodos = milissegundos;
	}

	/** O pedido {@code "POST /customers"} é processado e só depois demora (o prazo do cliente estoura com o recurso já criado). Vale uma vez. */
	public void demorarDepoisDeProcessar(String rota, long milissegundos) {
		demoraDepoisDeProcessar.put(rota, milissegundos);
	}

	/** Os próximos {@code vezes} pedidos desta rota ({@code "DELETE /subscriptions"}, {@code "POST /payments"}...) respondem {@code 500}. */
	public void falharAsProximas(String rota, int vezes) {
		falhasPorRota.put(rota, vezes);
	}

	/** Segura o {@code GET /payments/{id}} até o teste soltar o trinco (para provar que o {@code 200} do webhook não espera o tratamento). */
	public CountDownLatch segurarALeituraDaCobranca() {
		trinco = new CountDownLatch(1);
		return trinco;
	}

	public void soltar() {
		var t = trinco;
		if (t != null) {
			t.countDown();
		}
	}

	/** Uma cobrança que existe no Asaas (por exemplo, paga sem nenhum webhook entregue). Devolve o id. */
	public String cobranca(String cliente, String assinatura, String status, String vencimento, String valor, String billingType) {
		String id = "pay_teste_" + sequencia.incrementAndGet();
		var c = new LinkedHashMap<String, Object>();
		c.put("object", "payment");
		c.put("id", id);
		c.put("customer", cliente);
		c.put("subscription", assinatura);
		c.put("value", new java.math.BigDecimal(valor));
		c.put("dueDate", vencimento);
		c.put("status", status);
		c.put("billingType", billingType);
		c.put("invoiceUrl", "https://sandbox.asaas.test/i/" + id);
		c.put("deleted", false);
		cobrancas.put(id, c);
		return id;
	}

	public void status(String idDaCobranca, String status) {
		cobrancas.get(idDaCobranca).put("status", status);
	}

	public void paga(String idDaCobranca, String data) {
		var c = cobrancas.get(idDaCobranca);
		c.put("status", "RECEIVED");
		c.put("paymentDate", data);
	}

	public void remover(String idDaCobranca) {
		cobrancas.get(idDaCobranca).put("deleted", true);
	}

	public void trocarValorDaCobranca(String idDaCobranca, String valor) {
		cobrancas.get(idDaCobranca).put("value", new java.math.BigDecimal(valor));
	}

	// --- o que o teste lê ---

	public List<Pedido> pedidos() {
		return List.copyOf(pedidos);
	}

	/** Os pedidos de um método cujo caminho começa com o prefixo ({@code "POST", "/customers"}). */
	public List<Pedido> pedidos(String metodo, String prefixo) {
		return pedidos.stream().filter(p -> p.metodo().equals(metodo) && p.caminho().startsWith(prefixo)).toList();
	}

	public int quantosClientes() {
		return clientes.size();
	}

	public int quantasAssinaturas() {
		return assinaturas.size();
	}

	public Map<String, Object> assinatura(String id) {
		return assinaturas.get(id);
	}

	public List<String> idsDeAssinaturas() {
		return new ArrayList<>(assinaturas.keySet());
	}

	public Map<String, Object> cobrancaDe(String id) {
		return cobrancas.get(id);
	}

	public List<String> idsDeCobrancas() {
		return new ArrayList<>(cobrancas.keySet());
	}

	/** O cliente como o falso o guarda (o que o último POST trouxe, somado). */
	public Map<String, Object> cliente(String id) {
		return clientes.get(id);
	}

	public String idDoCliente() {
		return clientes.keySet().stream().findFirst().orElseThrow();
	}

	// --- o servidor ---

	private void tratar(HttpExchange troca) throws IOException {
		String metodo = troca.getRequestMethod();
		String caminho = troca.getRequestURI().getPath().substring("/v3".length());
		String consulta = troca.getRequestURI().getRawQuery() == null ? "" : troca.getRequestURI().getRawQuery();
		String corpo = new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		var cabecalhos = new LinkedHashMap<String, String>();
		troca.getRequestHeaders().forEach((k, v) -> cabecalhos.put(k.toLowerCase(java.util.Locale.ROOT), v.getFirst()));
		pedidos.add(new Pedido(metodo, caminho, consulta, cabecalhos, corpo));
		try {
			if (demoraDeTodos > 0) {
				Thread.sleep(demoraDeTodos);
			}
			if (statusFixo != 0) {
				responder(troca, statusFixo, corpoFixo);
				return;
			}
			if (!CHAVE.equals(cabecalhos.get("access_token")) || cabecalhos.getOrDefault("user-agent", "").isBlank()) {
				responder(troca, 401, "{\"errors\":[{\"code\":\"invalid_access_token\",\"description\":\"A chave de API informada não é válida.\"}]}");
				return;
			}
			String chave = metodo + " /" + caminho.split("/")[1];
			Integer restantes = falhasPorRota.get(chave);
			if (restantes != null && restantes > 0) {
				falhasPorRota.put(chave, restantes - 1);
				responder(troca, 500, "{}");
				return;
			}
			if (caminho.startsWith("/payments/") && metodo.equals("GET") && trinco != null) {
				trinco.await(30, java.util.concurrent.TimeUnit.SECONDS);
			}
			Object resposta = rotear(metodo, caminho, consulta, corpo);
			Long depois = demoraDepoisDeProcessar.remove(metodo + " " + caminho);
			if (depois != null) {
				Thread.sleep(depois);
			}
			if (resposta instanceof Integer status) {
				responder(troca, status, "{}");
			}
			else {
				responder(troca, 200, JSON.writeValueAsString(resposta));
			}
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
		catch (IOException ioDaResposta) {
			// o cliente já foi embora (prazo estourado): nada a fazer
		}
		catch (RuntimeException erro) {
			responder(troca, 400, "{\"errors\":[{\"code\":\"invalid_action\",\"description\":\"" + erro.getClass().getSimpleName() + "\"}]}");
		}
	}

	private static void responder(HttpExchange troca, int status, String corpo) throws IOException {
		byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
		troca.getResponseHeaders().add("Content-Type", "application/json");
		troca.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		if (bytes.length > 0) {
			try (var saida = troca.getResponseBody()) {
				saida.write(bytes);
			}
		}
		troca.close();
	}

	private static Map<String, String> parametros(String consulta) {
		var m = new LinkedHashMap<String, String>();
		for (String par : consulta.split("&")) {
			if (par.isBlank()) {
				continue;
			}
			int i = par.indexOf('=');
			m.put(URLDecoder.decode(i < 0 ? par : par.substring(0, i), StandardCharsets.UTF_8),
					i < 0 ? "" : URLDecoder.decode(par.substring(i + 1), StandardCharsets.UTF_8));
		}
		return m;
	}

	private static Map<String, Object> lista(List<Map<String, Object>> itens) {
		var m = new LinkedHashMap<String, Object>();
		m.put("object", "list");
		m.put("hasMore", false);
		m.put("totalCount", itens.size());
		m.put("data", itens);
		return m;
	}

	private Object rotear(String metodo, String caminho, String consulta, String corpo) {
		var p = parametros(consulta);
		String[] partes = caminho.substring(1).split("/");
		switch (partes[0]) {
			case "customers" -> {
				if (metodo.equals("GET")) {
					return lista(clientes.values().stream()
							.filter(c -> p.get("externalReference") == null || p.get("externalReference").equals(c.get("externalReference"))).toList());
				}
				if (partes.length == 2) {
					var existente = clientes.get(partes[1]);
					if (existente == null) {
						return 404;
					}
					existente.putAll(JSON.readValue(corpo, Map.class));
					return existente;
				}
				var novo = new LinkedHashMap<String, Object>(JSON.readValue(corpo, Map.class));
				String id = "cus_teste_" + sequencia.incrementAndGet();
				novo.put("id", id);
				novo.put("object", "customer");
				clientes.put(id, novo);
				return novo;
			}
			case "subscriptions" -> {
				return assinaturas(metodo, partes, p, corpo);
			}
			case "payments" -> {
				return cobrancas(metodo, partes, p, corpo);
			}
			default -> {
				return 404;
			}
		}
	}

	private Object assinaturas(String metodo, String[] partes, Map<String, String> p, String corpo) {
		if (partes.length == 1) {
			if (metodo.equals("GET")) {
				return lista(assinaturas.values().stream()
						.filter(a -> p.get("externalReference") == null || p.get("externalReference").equals(a.get("externalReference"))).toList());
			}
			var nova = new LinkedHashMap<String, Object>(JSON.readValue(corpo, Map.class));
			if (!clientes.containsKey(nova.get("customer"))) {
				throw new IllegalArgumentException("cliente");
			}
			String id = "sub_teste_" + sequencia.incrementAndGet();
			nova.put("id", id);
			nova.put("object", "subscription");
			assinaturas.put(id, nova);
			cobranca((String) nova.get("customer"), id, "PENDING", (String) nova.get("nextDueDate"), String.valueOf(nova.get("value")),
					(String) nova.get("billingType"));
			return nova;
		}
		var existente = assinaturas.get(partes[1]);
		if (existente == null) {
			return 404;
		}
		if (partes.length == 3 && partes[2].equals("payments")) {
			return lista(cobrancas.values().stream().filter(c -> partes[1].equals(c.get("subscription"))).toList());
		}
		if (metodo.equals("DELETE")) {
			assinaturas.remove(partes[1]);
			return Map.of("deleted", true, "id", partes[1]);
		}
		existente.putAll(JSON.readValue(corpo, Map.class));
		return existente;
	}

	private Object cobrancas(String metodo, String[] partes, Map<String, String> p, String corpo) {
		if (partes.length == 1) {
			return lista(cobrancas.values().stream().filter(c -> (p.get("subscription") == null || p.get("subscription").equals(c.get("subscription")))
					&& (p.get("customer") == null || p.get("customer").equals(c.get("customer")))).toList());
		}
		var c = cobrancas.get(partes[1]);
		if (c == null) {
			return 404;
		}
		if (metodo.equals("POST")) {
			var corpoJson = JSON.readTree(corpo);
			c.put("value", corpoJson.get("value").decimalValue());
		}
		return c;
	}
}
