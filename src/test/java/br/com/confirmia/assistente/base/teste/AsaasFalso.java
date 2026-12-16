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
	private final Map<String, Map<String, Object>> checkouts = new ConcurrentHashMap<>();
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
		checkouts.clear();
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

	/**
	 * "Pagar o checkout" (spec AS, DAS.2): como no sandbox, o cartão fica guardado e <b>nada é cobrado no ato</b>; nasce a assinatura com {@code checkoutSession} (o id do checkout) no
	 * vencimento pedido e a 1ª cobrança {@code PENDING}, também com {@code checkoutSession}. O {@code externalReference} do checkout não passa para a assinatura. Devolve o id da assinatura.
	 */
	@SuppressWarnings("unchecked")
	public String pagarCheckout(String checkoutId) {
		var checkout = checkouts.get(checkoutId);
		var item = ((List<Map<String, Object>>) checkout.get("items")).getFirst();
		var plano = (Map<String, Object>) checkout.get("subscription");
		String id = "sub_teste_" + sequencia.incrementAndGet();
		var nova = new LinkedHashMap<String, Object>();
		nova.put("object", "subscription");
		nova.put("id", id);
		nova.put("customer", checkout.get("customer"));
		nova.put("billingType", "CREDIT_CARD");
		nova.put("value", item.get("value"));
		nova.put("nextDueDate", plano.get("nextDueDate"));
		nova.put("cycle", plano.get("cycle"));
		nova.put("status", "ACTIVE");
		nova.put("deleted", false);
		nova.put("checkoutSession", checkoutId);
		assinaturas.put(id, nova);
		String cobranca = cobranca((String) nova.get("customer"), id, "PENDING", (String) nova.get("nextDueDate"), String.valueOf(nova.get("value")),
				"CREDIT_CARD");
		cobrancas.get(cobranca).put("checkoutSession", checkoutId);
		return id;
	}

	/** Uma assinatura que veio de um checkout que não é nosso (o {@code SUBSCRIPTION_CREATED} dela é ignorado). Devolve o id. */
	public String assinaturaDeCheckoutAlheio(String cliente) {
		String id = "sub_teste_" + sequencia.incrementAndGet();
		var nova = new LinkedHashMap<String, Object>();
		nova.put("object", "subscription");
		nova.put("id", id);
		nova.put("customer", cliente);
		nova.put("billingType", "CREDIT_CARD");
		nova.put("value", new java.math.BigDecimal("10.00"));
		nova.put("nextDueDate", "2026-12-05");
		nova.put("cycle", "MONTHLY");
		nova.put("status", "ACTIVE");
		nova.put("deleted", false);
		nova.put("checkoutSession", "chk_de_outro");
		assinaturas.put(id, nova);
		return id;
	}

	/** Pagar a 1ª parcela no cartão confirma as 12 na hora (sandbox, spec A "Conferido no sandbox", item 6). */
	public void pagarParcelamento(String installment, String data) {
		cobrancas.values().stream().filter(c -> installment.equals(c.get("installment"))).forEach(c -> {
			c.put("status", "CONFIRMED");
			c.put("confirmedDate", data);
			c.put("paymentDate", data);
		});
	}

	/** Um customer que já existe no Asaas (sem {@code mobilePhone}), sem contar como pedido. Devolve o id. */
	public String semearCliente(String nome, String cpfCnpj, String email, String externalReference) {
		String id = "cus_teste_" + sequencia.incrementAndGet();
		var novo = new LinkedHashMap<String, Object>();
		novo.put("id", id);
		novo.put("object", "customer");
		novo.put("name", nome);
		novo.put("cpfCnpj", cpfCnpj);
		novo.put("email", email);
		novo.put("externalReference", externalReference);
		clientes.put(id, novo);
		return id;
	}

	public Map<String, Object> checkout(String id) {
		return checkouts.get(id);
	}

	public List<String> idsDeCheckouts() {
		return new ArrayList<>(checkouts.keySet());
	}

	public List<Map<String, Object>> cobrancasDoParcelamento(String installment) {
		return cobrancas.values().stream().filter(c -> installment.equals(c.get("installment")))
				.sorted(java.util.Comparator.comparing(c -> (String) c.get("dueDate"))).toList();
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
		catch (RecusaDoObjeto recusa) {
			responder(troca, 400, "{\"errors\":[{\"code\":\"invalid_object\",\"description\":\"" + recusa.getMessage() + "\"}]}");
		}
		catch (RuntimeException erro) {
			responder(troca, 400, "{\"errors\":[{\"code\":\"invalid_action\",\"description\":\"" + erro.getClass().getSimpleName() + "\"}]}");
		}
	}

	/** O 400 {@code invalid_object} do Asaas real (campo inválido no corpo). */
	private static final class RecusaDoObjeto extends RuntimeException {

		RecusaDoObjeto(String descricao) {
			super(descricao);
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
			case "checkouts" -> {
				if (!metodo.equals("POST") || partes.length != 1) {
					return 404;
				}
				var novo = new LinkedHashMap<String, Object>(JSON.readValue(corpo, Map.class));
				if (novo.get("customer") != null && !clientes.containsKey(novo.get("customer"))) {
					throw new IllegalArgumentException("cliente");
				}
				// Como o sandbox: o checkout recusa o customer sem telefone (400 invalid_object); aceita celular (mobilePhone) ou fixo (phone)
				if (novo.get("customer") != null) {
					var doCliente = clientes.get(novo.get("customer"));
					Object celular = doCliente.get("mobilePhone") != null ? doCliente.get("mobilePhone") : doCliente.get("phone");
					if (celular == null || celular.toString().isBlank()) {
						throw new RecusaDoObjeto("O campo phone deve existir");
					}
				}
				if (novo.get("items") instanceof List<?> itens) {
					for (Object item : itens) {
						if (item instanceof Map<?, ?> m && m.get("name") instanceof String nome && nome.codePointCount(0, nome.length()) > 30) {
							throw new RecusaDoObjeto("O campo name só pode conter no máximo 30 caracteres.");
						}
					}
				}
				String id = "chk_teste_" + sequencia.incrementAndGet();
				novo.put("id", id);
				novo.put("object", "checkout");
				novo.put("link", "https://sandbox.asaas.test/checkoutSession/show?id=" + id);
				checkouts.put(id, novo);
				return novo;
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
						.filter(a -> p.get("externalReference") == null || p.get("externalReference").equals(a.get("externalReference")))
						.filter(a -> p.get("customer") == null || p.get("customer").equals(a.get("customer"))).toList());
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
		if (metodo.equals("GET")) {
			return existente;
		}
		if (metodo.equals("DELETE")) {
			assinaturas.remove(partes[1]);
			return Map.of("deleted", true, "id", partes[1]);
		}
		existente.putAll(JSON.readValue(corpo, Map.class));
		return existente;
	}

	private Object cobrancas(String metodo, String[] partes, Map<String, String> p, String corpo) {
		if (partes.length == 1 && metodo.equals("POST")) {
			return criarCobranca(JSON.readValue(corpo, Map.class));
		}
		if (partes.length == 1) {
			return lista(cobrancas.values().stream().filter(c -> (p.get("subscription") == null || p.get("subscription").equals(c.get("subscription")))
					&& (p.get("installment") == null || p.get("installment").equals(c.get("installment")))
					&& (p.get("externalReference") == null || p.get("externalReference").equals(c.get("externalReference")))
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

	/** {@code POST /payments}: avulsa, ou parcelada quando traz {@code installmentCount} (N cobranças do mesmo {@code installment}, vencimentos mensais, valor = total / N). Devolve a 1ª. */
	@SuppressWarnings("unchecked")
	private Object criarCobranca(Map<String, Object> pedido) {
		if (!clientes.containsKey(pedido.get("customer"))) {
			throw new IllegalArgumentException("cliente");
		}
		int parcelas = pedido.get("installmentCount") == null ? 1 : ((Number) pedido.get("installmentCount")).intValue();
		var total = new java.math.BigDecimal(String.valueOf(pedido.getOrDefault("totalValue", pedido.get("value"))));
		var vencimento = java.time.LocalDate.parse((String) pedido.get("dueDate"));
		String parcelamento = parcelas > 1 ? "ins_teste_" + sequencia.incrementAndGet() : null;
		Map<String, Object> primeira = null;
		for (int i = 0; i < parcelas; i++) {
			String id = cobranca((String) pedido.get("customer"), null, "PENDING", vencimento.plusMonths(i).toString(),
					total.divide(java.math.BigDecimal.valueOf(parcelas), 2, java.math.RoundingMode.HALF_UP).toPlainString(),
					(String) pedido.get("billingType"));
			var c = cobrancas.get(id);
			c.put("installment", parcelamento);
			c.put("externalReference", pedido.get("externalReference"));
			c.put("installmentNumber", i + 1);
			if (primeira == null) {
				primeira = c;
			}
		}
		return primeira;
	}
}
