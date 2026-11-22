package br.com.confirmia.assistente.agentes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicReference;

import tools.jackson.databind.JsonNode;

/**
 * Spec 17 (D15): o roteiro da Anthropic falsa para a assistente técnica, no lugar do {@code ClienteFalso} do Python
 * (test_spec42_assistente.py:72-89). A AnthropicFalsa da spec 10 é de pacote: esta ponte pública fica no mesmo pacote e só usa o
 * que ela já tem (fila por regra, atraso, silêncio, conexão fechada, cabeçalhos). Cada item do roteiro é uma resposta JSON
 * ({@code content}, {@code stop_reason}, {@code usage}, inclusive {@code content: null} e {@code usage: null}), um status de erro
 * (com ou sem {@code x-should-retry}), um atraso, o silêncio ou o fechamento da conexão. Roteiro esgotado, responde o padrão do
 * Python: {@code Pronto.\n\nFontes: manual técnico}. Tudo no loopback; nenhuma chamada real.
 */
public final class PonteDaAssistente {

	/** O texto de {@code ClienteFalso._criar} quando o roteiro acaba (at.py: test_spec42_assistente.py:84). */
	public static final String PADRAO = "Pronto.\n\nFontes: manual técnico";

	private PonteDaAssistente() {
	}

	/** Um item do roteiro (opaco). */
	public static final class Item {

		final AnthropicFalsa.Resposta resposta;
		final long atrasoMs;

		private Item(AnthropicFalsa.Resposta resposta, long atrasoMs) {
			this.resposta = resposta;
			this.atrasoMs = atrasoMs;
		}

		/** O mesmo item, respondido só depois de {@code ms} (o {@code asyncio.sleep} dos testes de prazo). */
		public Item atrasada(long ms) {
			return new Item(resposta, ms);
		}

		/** Com o usage dado (entrada, cache lido, cache gravado, saída). */
		public Item comUso(int entrada, int cacheLido, int cacheGravado, int saida) {
			return new Item(resposta.comUso(entrada, cacheLido, cacheGravado, saida, 0), atrasoMs);
		}

		/** O objeto usage cru: {@code null}, valores ruins. */
		public Item comUsoCru(Object usage) {
			return new Item(resposta.comUsoCru(usage), atrasoMs);
		}

		public Item comCabecalho(String nome, String valor) {
			return new Item(resposta.comCabecalho(nome, valor), atrasoMs);
		}
	}

	/** Um bloco tool_use de {@link #varias}: (nome, entrada), com id {@code tu_<i>} pela posição. */
	public record Chamada(String nome, Object entrada) {
	}

	public static Chamada chamada(String nome, Object entrada) {
		return new Chamada(nome, entrada);
	}

	// --- builders ---

	public static Item texto(String texto) {
		return new Item(AnthropicFalsa.Resposta.texto(texto), 0);
	}

	public static Item texto(String texto, String stopReason) {
		return new Item(AnthropicFalsa.Resposta.texto(texto, stopReason), 0);
	}

	/** Um tool_use só, id {@code tu_1} (o {@code resposta_ferramenta} do conftest). */
	public static Item ferramenta(String nome, Map<String, Object> entrada) {
		return ferramenta(nome, entrada, "tu_1");
	}

	public static Item ferramenta(String nome, Map<String, Object> entrada, String id) {
		return new Item(AnthropicFalsa.Resposta.ferramenta(id, nome, entrada), 0);
	}

	/** Vários tool_use na mesma resposta ({@code varias_ferramentas}): ids {@code tu_0}, {@code tu_1}... e stop_reason tool_use. */
	public static Item varias(Chamada... chamadas) {
		return variasComParada("tool_use", chamadas);
	}

	public static Item variasComParada(String stopReason, Chamada... chamadas) {
		var blocos = new ArrayList<Object>();
		for (int i = 0; i < chamadas.length; i++) {
			var b = new LinkedHashMap<String, Object>();
			b.put("type", "tool_use");
			b.put("id", "tu_" + i);
			b.put("name", chamadas[i].nome());
			b.put("input", chamadas[i].entrada());
			blocos.add(b);
		}
		return new Item(AnthropicFalsa.Resposta.blocos(stopReason, blocos.toArray()), 0);
	}

	/** Blocos quaisquer (thinking, text, tool_use...) com o stop_reason dado. */
	public static Item blocos(String stopReason, Object... blocos) {
		return new Item(AnthropicFalsa.Resposta.blocos(stopReason, blocos), 0);
	}

	public static Map<String, Object> bloco(String tipo, String chave, Object valor) {
		return AnthropicFalsa.Resposta.bloco(tipo, chave, valor);
	}

	/** {@code content: null} no JSON da resposta. */
	public static Item conteudoNulo(String stopReason) {
		return new Item(new AnthropicFalsa.Resposta(200, stopReason, null, Map.of("input_tokens", 10, "output_tokens", 5), Map.of(),
				ServidorLoopback.Modo.NORMAL, null), 0);
	}

	/** Um texto cujo JSON leva escapes crus (ex.: o surrogate solto {@code \ud83d}, que o Jackson recusa gerar). */
	public static Item textoComJsonCru(String literalDoTextoNoJson) {
		String corpo = "{\"id\":\"msg_falsa_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"m\",\"content\":[{\"type\":\"text\","
				+ "\"text\":\"" + literalDoTextoNoJson + "\"}],\"stop_reason\":\"end_turn\",\"stop_sequence\":null,"
				+ "\"usage\":{\"input_tokens\":10,\"cache_read_input_tokens\":0,\"cache_creation_input_tokens\":0,\"output_tokens\":5}}";
		return new Item(AnthropicFalsa.Resposta.corpoCru(200, corpo), 0);
	}

	public static Item erro(int status) {
		return new Item(AnthropicFalsa.Resposta.erro(status, "api_error"), 0);
	}

	/** Erro com um corpo que carrega um segredo e um trecho da pergunta (a mensagem nunca pode ir ao log nem à resposta). */
	public static Item erroComCorpo(int status, String corpo) {
		return new Item(AnthropicFalsa.Resposta.corpoCru(status, corpo), 0);
	}

	public static Item erroSemRetentativa(int status) {
		return new Item(AnthropicFalsa.Resposta.erro(status, "api_error").comCabecalho("x-should-retry", "false"), 0);
	}

	public static Item erroComRetryAfter(int status, int segundos) {
		return new Item(AnthropicFalsa.Resposta.erro(status, "rate_limit_error").comCabecalho("retry-after", String.valueOf(segundos)), 0);
	}

	/** Nunca responde (até zerar): estoura a leitura da etapa ou o prazo total. */
	public static Item silencio() {
		return new Item(AnthropicFalsa.Resposta.silencio(), 0);
	}

	/** Fecha a conexão sem responder. */
	public static Item derrubar() {
		return new Item(AnthropicFalsa.Resposta.derrubar(), 0);
	}

	// --- roteiro ---

	private static final ConcurrentLinkedDeque<Item> FILA = new ConcurrentLinkedDeque<>();
	private static final AtomicReference<Item> PADRAO_DO_TESTE = new AtomicReference<>();

	/** Zera a falsa e instala o roteiro vazio (cada teste chama). */
	public static void zerar() {
		var falsa = AnthropicFalsa.compartilhada();
		falsa.zerar();
		FILA.clear();
		PADRAO_DO_TESTE.set(null);
		falsa.regra(p -> {
			Item item = FILA.pollFirst();
			if (item == null) {
				item = PADRAO_DO_TESTE.get();
			}
			if (item == null) {
				item = texto(PADRAO);
			}
			if (item.atrasoMs > 0) {
				try {
					Thread.sleep(item.atrasoMs);
				}
				catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			return item.resposta;
		});
	}

	/** Enfileira respostas, consumidas na ordem dos pedidos. */
	public static void roteiro(Item... itens) {
		for (Item i : itens) {
			FILA.addLast(i);
		}
	}

	/** Enfileira o mesmo item {@code n} vezes ({@code [resposta_ferramenta(...)] * 30}). */
	public static void repetir(int n, Item item) {
		for (int i = 0; i < n; i++) {
			FILA.addLast(item);
		}
	}

	/** O que responder quando a fila acaba (as perguntas concorrentes: {@code [lenta] * 50}). */
	public static void padrao(Item item) {
		PADRAO_DO_TESTE.set(item);
	}

	// --- o que a falsa viu ---

	/** O corpo JSON de cada {@code POST /v1/messages}, na ordem em que chegaram. */
	public static List<JsonNode> chamadas() {
		var l = new ArrayList<JsonNode>();
		for (var p : AnthropicFalsa.compartilhada().pedidos()) {
			l.add(p.json());
		}
		return l;
	}

	/** Os corpos crus (texto), para varrer segredos sem reserializar. */
	public static List<String> corpos() {
		var l = new ArrayList<String>();
		for (var p : AnthropicFalsa.compartilhada().pedidos()) {
			l.add(p.texto());
		}
		return l;
	}

	/** Os cabeçalhos (minúsculos) de cada pedido, na mesma ordem. */
	public static List<Map<String, String>> cabecalhos() {
		var l = new ArrayList<Map<String, String>>();
		for (var p : AnthropicFalsa.compartilhada().pedidos()) {
			l.add(p.headers());
		}
		return l;
	}

	/** Tudo que chegou à falsa fora de {@code POST /v1/messages} ou sem a chave sintética: nunca pode haver. */
	public static List<String> forasDoContrato() {
		var l = new ArrayList<String>(AnthropicFalsa.compartilhada().estranhas());
		l.addAll(AnthropicFalsa.compartilhada().semChave());
		return l;
	}

	public static String chave() {
		return AnthropicFalsa.CHAVE;
	}
}
