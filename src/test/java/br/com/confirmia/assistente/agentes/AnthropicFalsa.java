package br.com.confirmia.assistente.agentes;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;

import br.com.confirmia.assistente.agentes.ServidorLoopback.Modo;
import br.com.confirmia.assistente.agentes.ServidorLoopback.Pedido;
import br.com.confirmia.assistente.agentes.ServidorLoopback.Resp;
import tools.jackson.databind.JsonNode;

/**
 * A Anthropic falsa da spec 10 (D15): {@code POST /v1/messages} no loopback, com roteiro determinístico por modelo (uma fila),
 * como o ClaudeFalso do conftest.py. Sem roteiro responde "resposta do agente" (e "NADA" para o claude-haiku-4-5). Registra
 * cada pedido, exige a chave sintética e nunca fala com a rede. Uma instância por JVM; cada teste chama {@link #zerar()}.
 */
final class AnthropicFalsa {

	static final String CHAVE = "chave-anthropic-falsa-5c81d2e7";
	/** O corpo que a falsa põe nos erros: nunca pode aparecer no log (D14). */
	static final String CORPO_DO_ERRO = "corpo-de-erro-da-falsa-9d2f4a";
	static final String HAIKU = "claude-haiku-4-5";

	private static AnthropicFalsa unica;

	static synchronized AnthropicFalsa compartilhada() {
		if (unica == null) {
			unica = new AnthropicFalsa();
		}
		return unica;
	}

	/** Uma resposta do roteiro. */
	record Resposta(int status, String stopReason, List<Object> blocos, Object usage, Map<String, String> cabecalhos,
			Modo modo, String corpoCru) {

		private static Map<String, Object> usoPadrao() {
			return uso(10, 0, 0, 5, 0);
		}

		static Map<String, Object> uso(int entrada, int cacheLido, int cacheGravado, int saida, int buscas) {
			var m = new LinkedHashMap<String, Object>();
			m.put("input_tokens", entrada);
			m.put("cache_read_input_tokens", cacheLido);
			m.put("cache_creation_input_tokens", cacheGravado);
			m.put("output_tokens", saida);
			m.put("server_tool_use", Map.of("web_search_requests", buscas));
			return m;
		}

		static Resposta texto(String texto) {
			return texto(texto, "end_turn");
		}

		static Resposta texto(String texto, String stopReason) {
			return new Resposta(200, stopReason, List.of(Map.of("type", "text", "text", texto)), usoPadrao(), Map.of(),
					Modo.NORMAL, null);
		}

		static Resposta blocos(String stopReason, Object... blocos) {
			return new Resposta(200, stopReason, List.of(blocos), usoPadrao(), Map.of(), Modo.NORMAL, null);
		}

		static Map<String, Object> bloco(String tipo, String chave, Object valor) {
			var m = new LinkedHashMap<String, Object>();
			m.put("type", tipo);
			m.put(chave, valor);
			return m;
		}

		static Map<String, Object> toolUse(String id, String nome, Map<String, Object> entrada) {
			var m = new LinkedHashMap<String, Object>();
			m.put("type", "tool_use");
			m.put("id", id);
			m.put("name", nome);
			m.put("input", entrada);
			return m;
		}

		/** Resposta com um só tool_use (stop_reason tool_use). */
		static Resposta ferramenta(String id, String nome, Map<String, Object> entrada) {
			return new Resposta(200, "tool_use", List.of(toolUse(id, nome, entrada)), usoPadrao(), Map.of(), Modo.NORMAL, null);
		}

		static Resposta erro(int status, String tipo) {
			String corpo = "{\"type\":\"error\",\"error\":{\"type\":\"" + tipo + "\",\"message\":\"" + CORPO_DO_ERRO + "\"}}";
			return new Resposta(status, null, null, null, Map.of(), Modo.NORMAL, corpo);
		}

		static Resposta corpoCru(int status, String corpo) {
			return new Resposta(status, null, null, null, Map.of(), Modo.NORMAL, corpo);
		}

		static Resposta silencio() {
			return new Resposta(0, null, null, null, Map.of(), Modo.SILENCIO, null);
		}

		static Resposta derrubar() {
			return new Resposta(0, null, null, null, Map.of(), Modo.DERRUBAR, null);
		}

		Resposta comUso(int entrada, int cacheLido, int cacheGravado, int saida, int buscas) {
			return new Resposta(status, stopReason, blocos, uso(entrada, cacheLido, cacheGravado, saida, buscas), cabecalhos,
					modo, corpoCru);
		}

		/** O objeto usage cru (valores ruins: null, bool, texto, real, negativo...). */
		Resposta comUsoCru(Object usage) {
			return new Resposta(status, stopReason, blocos, usage, cabecalhos, modo, corpoCru);
		}

		Resposta comCabecalho(String nome, String valor) {
			var novo = new LinkedHashMap<>(cabecalhos);
			novo.put(nome, valor);
			return new Resposta(status, stopReason, blocos, usage, novo, modo, corpoCru);
		}
	}

	/** Segura (antes de responder) os pedidos que casam, até {@link #liberar()}. */
	static final class Retencao {

		private final Predicate<Pedido> alvo;
		private final AtomicInteger entradas = new AtomicInteger();
		private final CountDownLatch liberar = new CountDownLatch(1);

		Retencao(Predicate<Pedido> alvo) {
			this.alvo = alvo;
		}

		int entradas() {
			return entradas.get();
		}

		boolean aguardarEntradas(int n) {
			long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			while (System.nanoTime() < limite) {
				if (entradas.get() >= n) {
					return true;
				}
				try {
					Thread.sleep(10);
				}
				catch (InterruptedException erro) {
					Thread.currentThread().interrupt();
					return false;
				}
			}
			return entradas.get() >= n;
		}

		void liberar() {
			liberar.countDown();
		}
	}

	private final ServidorLoopback servidor;
	private final Map<String, ConcurrentLinkedDeque<Resposta>> filas = new ConcurrentHashMap<>();
	private final List<Retencao> retencoes = new CopyOnWriteArrayList<>();
	private final List<String> semChave = new CopyOnWriteArrayList<>();
	private final List<String> estranhas = new CopyOnWriteArrayList<>();
	private volatile Function<Pedido, Resposta> regra;

	private AnthropicFalsa() {
		servidor = new ServidorLoopback("anthropic-falsa-mensagens", this::tratar);
	}

	String url() {
		return servidor.url();
	}

	void zerar() {
		liberarTudo();
		servidor.zerar();
		filas.clear();
		retencoes.clear();
		semChave.clear();
		estranhas.clear();
		regra = null;
	}

	void liberarTudo() {
		retencoes.forEach(Retencao::liberar);
	}

	/** A fila de respostas de um modelo (consumidas em ordem; vazia, vale a regra e depois o padrão). */
	void roteiro(String modelo, Resposta... respostas) {
		filas.computeIfAbsent(modelo, m -> new ConcurrentLinkedDeque<>()).addAll(List.of(respostas));
	}

	/** Regra dinâmica, usada quando a fila do modelo está vazia; devolve null para cair no padrão. */
	void regra(Function<Pedido, Resposta> nova) {
		regra = nova;
	}

	Retencao segurar(Predicate<Pedido> alvo) {
		var r = new Retencao(alvo);
		retencoes.add(r);
		return r;
	}

	Retencao segurarHaiku() {
		return segurar(p -> HAIKU.equals(modeloDe(p)));
	}

	/** Todo POST /v1/messages, na ordem em que chegou. */
	List<Pedido> pedidos() {
		return servidor.pedidos().stream().filter(p -> "/v1/messages".equals(p.caminho())).toList();
	}

	/** Os do modelo (exatamente). */
	List<Pedido> pedidos(String modelo) {
		return pedidos().stream().filter(p -> modelo.equals(modeloDe(p))).toList();
	}

	/** Os que não são o Haiku da memória: as chamadas do laço do agente. */
	List<Pedido> doAgente() {
		return pedidos().stream().filter(p -> !HAIKU.equals(modeloDe(p))).toList();
	}

	List<Pedido> doHaiku() {
		return pedidos(HAIKU);
	}

	List<String> semChave() {
		return new ArrayList<>(semChave);
	}

	List<String> estranhas() {
		return new ArrayList<>(estranhas);
	}

	int maximoSimultaneo() {
		return servidor.maximoSimultaneo();
	}

	static String modeloDe(Pedido p) {
		try {
			return p.json().path("model").asString();
		}
		catch (Exception erro) {
			return "";
		}
	}

	private Resp tratar(Pedido p) throws Exception {
		if (!"POST".equals(p.metodo()) || !"/v1/messages".equals(p.caminho())) {
			estranhas.add(p.metodo() + " " + p.caminho());
			return Resp.json(404, "{\"type\":\"error\"}");
		}
		if (!CHAVE.equals(p.header("x-api-key"))) {
			semChave.add(p.caminho());
			return Resp.json(401, "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\"}}");
		}
		String modelo = modeloDe(p);
		for (Retencao r : retencoes) {
			if (r.alvo.test(p)) {
				r.entradas.incrementAndGet();
				if (!r.liberar.await(40, TimeUnit.SECONDS)) {
					throw new IllegalStateException("retenção nunca liberada (teste travado)");
				}
			}
		}
		Resposta r = null;
		var fila = filas.get(modelo);
		if (fila != null) {
			r = fila.pollFirst();
		}
		if (r == null && regra != null) {
			// a regra é lógica do teste e pode consultar o banco: a thread do servidor falso roda no cliente do teste (spec F2a)
			var daRegra = regra;
			r = ContextoDoCliente.executar(new IdDoCliente(1), () -> daRegra.apply(p));
		}
		if (r == null) {
			r = Resposta.texto(HAIKU.equals(modelo) ? "NADA" : "resposta do agente");
		}
		return converter(r, modelo);
	}

	private static Resp converter(Resposta r, String modelo) {
		if (r.modo() == Modo.SILENCIO) {
			return Resp.silencio();
		}
		if (r.modo() == Modo.DERRUBAR) {
			return Resp.derrubar();
		}
		String corpo;
		if (r.corpoCru() != null) {
			corpo = r.corpoCru();
		}
		else {
			var m = new LinkedHashMap<String, Object>();
			m.put("id", "msg_falsa_1");
			m.put("type", "message");
			m.put("role", "assistant");
			m.put("model", modelo);
			m.put("content", r.blocos());
			m.put("stop_reason", r.stopReason());
			m.put("stop_sequence", null);
			m.put("usage", r.usage());
			corpo = ServidorLoopback.JSON.writeValueAsString(m);
		}
		Resp resp = Resp.de(r.status(), "application/json", corpo.getBytes(StandardCharsets.UTF_8));
		for (var e : r.cabecalhos().entrySet()) {
			resp = resp.com(e.getKey(), e.getValue());
		}
		return resp;
	}

	/** O JSON compacto de um bloco, como a falsa o emitiu (para conferir o eco byte a byte). */
	static String compacto(Object valor) {
		return ServidorLoopback.JSON.writeValueAsString(valor);
	}

	static JsonNode arvore(Object valor) {
		return ServidorLoopback.JSON.valueToTree(valor);
	}
}
