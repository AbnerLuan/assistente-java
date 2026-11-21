package br.com.confirmia.assistente.agentes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicReference;

import tools.jackson.databind.JsonNode;

/**
 * Ponte pública (spec 12a) para as falsas da spec 10, que são de pacote: o {@code atendimento/BaseDoAtendimento} usa a
 * AnthropicFalsa só como SENTINELA (todo teste da 12a termina com zero pedidos a ela, CA12.1) e o TranscritorFalso como o
 * transcritor lateral. Tudo no loopback; nenhuma regra nova aqui. Sem JID nem host neste arquivo (a TravaDoCerebroTest varre
 * este pacote).
 */
public final class PonteDasFalsas {

	private PonteDasFalsas() {
	}

	// --- Anthropic: sentinela ---

	public static String anthropicUrl() {
		return AnthropicFalsa.compartilhada().url();
	}

	public static String anthropicChave() {
		return AnthropicFalsa.CHAVE;
	}

	public static void anthropicZerar() {
		AnthropicFalsa.compartilhada().zerar();
	}

	/** Todo pedido que chegou à Anthropic falsa, de qualquer rota (inclusive os fora de POST /v1/messages). */
	public static int anthropicPedidos() {
		var falsa = AnthropicFalsa.compartilhada();
		return falsa.pedidos().size() + falsa.estranhas().size();
	}

	/** Os corpos dos pedidos à Anthropic falsa (para conferir que nenhum segredo entrou). */
	public static List<String> anthropicCorpos() {
		return AnthropicFalsa.compartilhada().pedidos().stream().map(p -> p.texto()).toList();
	}

	// --- transcritor lateral ---

	public static String transcritorUrl() {
		return TranscritorFalso.compartilhado().url();
	}

	public static void transcritorZerar() {
		TranscritorFalso.compartilhado().zerar();
	}

	public static void transcritorDevolver(String texto) {
		TranscritorFalso.compartilhado().devolver(texto);
	}

	public static void transcritorResponder(int status, String corpo) {
		TranscritorFalso.compartilhado().responder(status, corpo);
	}

	public static void transcritorSilencio() {
		TranscritorFalso.compartilhado().silencio();
	}

	public static int transcritorPedidos() {
		return TranscritorFalso.compartilhado().pedidos().size();
	}

	// --- spec 12b: o roteiro da IA na nuvem (a ferramenta decidir) ---

	/** Uma resposta do roteiro da nuvem (opaca: embrulha a Resposta da falsa, que é de pacote). */
	public static final class Nuvem {

		final AnthropicFalsa.Resposta resposta;

		private Nuvem(AnthropicFalsa.Resposta resposta) {
			this.resposta = resposta;
		}

		/** tool_use decidir com o input dado (stop_reason tool_use). */
		public static Nuvem decidir(Map<String, Object> entrada) {
			return new Nuvem(AnthropicFalsa.Resposta.ferramenta("toolu_falsa_1", "decidir", entrada));
		}

		public static Nuvem responder(String... mensagens) {
			var m = new LinkedHashMap<String, Object>();
			m.put("acao", "responder");
			m.put("mensagens", List.of(mensagens));
			return decidir(m);
		}

		public static Nuvem naoResponder(String motivo) {
			return decidir(Map.of("acao", "nao_responder", "motivo", motivo));
		}

		public static Nuvem transferir(String motivo, String mensagemCliente) {
			var m = new LinkedHashMap<String, Object>();
			m.put("acao", "transferir");
			m.put("motivo", motivo);
			if (mensagemCliente != null) {
				m.put("mensagem_cliente", mensagemCliente);
			}
			return decidir(m);
		}

		/** Uma ferramenta de outro nome (web_search, central_x...), com input objeto. */
		public static Nuvem ferramenta(String nome, Map<String, Object> entrada) {
			return new Nuvem(AnthropicFalsa.Resposta.ferramenta("toolu_falsa_2", nome, entrada));
		}

		/** tool_use decidir com input que não é objeto (texto, lista, número, null). */
		public static Nuvem decidirComEntradaCrua(Object entrada) {
			var bloco = new LinkedHashMap<String, Object>();
			bloco.put("type", "tool_use");
			bloco.put("id", "toolu_falsa_3");
			bloco.put("name", "decidir");
			bloco.put("input", entrada);
			return new Nuvem(AnthropicFalsa.Resposta.blocos("tool_use", bloco));
		}

		public static Nuvem texto(String texto) {
			return new Nuvem(AnthropicFalsa.Resposta.texto(texto));
		}

		/** Duas chamadas a decidir na mesma resposta. */
		public static Nuvem duasFerramentas(Map<String, Object> primeira, Map<String, Object> segunda) {
			return new Nuvem(AnthropicFalsa.Resposta.blocos("tool_use",
					AnthropicFalsa.Resposta.toolUse("toolu_falsa_4", "decidir", primeira),
					AnthropicFalsa.Resposta.toolUse("toolu_falsa_5", "decidir", segunda)));
		}

		/** O decidir válido mas com stop_reason max_tokens (resposta cortada). */
		public static Nuvem maxTokens(Map<String, Object> entrada) {
			return new Nuvem(AnthropicFalsa.Resposta.blocos("max_tokens",
					AnthropicFalsa.Resposta.toolUse("toolu_falsa_6", "decidir", entrada)));
		}

		public static Nuvem erro(int status) {
			return new Nuvem(AnthropicFalsa.Resposta.erro(status, "api_error"));
		}

		/** Erro que o SDK não repete: x-should-retry: false. */
		public static Nuvem erroSemRetentativa(int status) {
			return new Nuvem(AnthropicFalsa.Resposta.erro(status, "api_error").comCabecalho("x-should-retry", "false"));
		}

		public static Nuvem corpoCru(int status, String corpo) {
			return new Nuvem(AnthropicFalsa.Resposta.corpoCru(status, corpo));
		}

		/** Nunca responde (até zerar): estoura o timeout do cliente. */
		public static Nuvem silencio() {
			return new Nuvem(AnthropicFalsa.Resposta.silencio());
		}

		/** Fecha a conexão sem responder. */
		public static Nuvem derrubar() {
			return new Nuvem(AnthropicFalsa.Resposta.derrubar());
		}

		/** O usage da resposta: entrada, cache lido, cache gravado e saída. */
		public Nuvem comUso(int entrada, int cacheLido, int cacheGravado, int saida) {
			return new Nuvem(resposta.comUso(entrada, cacheLido, cacheGravado, saida, 0));
		}

		/** Sem o campo usage na resposta. */
		public Nuvem semUso() {
			return new Nuvem(resposta.comUsoCru(null));
		}
	}

	/** Um pedido que chegou à Anthropic falsa vindo do ATENDIMENTO. */
	public record PedidoNaNuvem(String texto, JsonNode json, Map<String, String> cabecalhos, String chave) {

		public String modelo() {
			return json.path("model").asString();
		}

		/** O texto do bloco user, como foi enviado. */
		public String usuario() {
			return json.path("messages").path(0).path("content").path(0).path("text").asString();
		}
	}

	private static final ConcurrentLinkedDeque<AnthropicFalsa.Resposta> NUVEM_FILA = new ConcurrentLinkedDeque<>();
	private static final AtomicReference<AnthropicFalsa.Resposta> NUVEM_PADRAO = new AtomicReference<>();
	private static final AtomicReference<AnthropicFalsa.Retencao> NUVEM_RETENCAO = new AtomicReference<>();

	/** Zera a falsa e instala o roteiro vazio: sem roteiro, a resposta é um texto (fora do contrato). */
	public static void nuvemZerar() {
		var falsa = AnthropicFalsa.compartilhada();
		falsa.zerar();
		NUVEM_FILA.clear();
		NUVEM_RETENCAO.set(null);
		NUVEM_PADRAO.set(null);
		falsa.regra(p -> {
			var r = NUVEM_FILA.pollFirst();
			return r != null ? r : NUVEM_PADRAO.get();
		});
	}

	/** A resposta quando o roteiro acabou (padrão: nenhuma, e a falsa responde um texto). */
	public static void nuvemPadrao(Nuvem resposta) {
		NUVEM_PADRAO.set(resposta.resposta);
	}

	/** Enfileira respostas (qualquer modelo), consumidas na ordem dos pedidos. */
	public static void nuvemRoteiro(Nuvem... respostas) {
		for (Nuvem r : respostas) {
			NUVEM_FILA.addLast(r.resposta);
		}
	}

	public static List<PedidoNaNuvem> nuvemPedidos() {
		var lista = new ArrayList<PedidoNaNuvem>();
		for (var p : AnthropicFalsa.compartilhada().pedidos()) {
			lista.add(new PedidoNaNuvem(p.texto(), p.json(), p.headers(), p.header("x-api-key")));
		}
		return lista;
	}

	/** Pedidos que não são POST /v1/messages (nenhum é esperado). */
	public static List<String> nuvemEstranhas() {
		return AnthropicFalsa.compartilhada().estranhas();
	}

	/** Pedidos sem a chave certa. */
	public static List<String> nuvemSemChave() {
		return AnthropicFalsa.compartilhada().semChave();
	}

	public static int nuvemMaximoSimultaneo() {
		return AnthropicFalsa.compartilhada().maximoSimultaneo();
	}

	/** Segura os próximos pedidos até {@link #nuvemLiberar()}. */
	public static void nuvemSegurar() {
		NUVEM_RETENCAO.set(AnthropicFalsa.compartilhada().segurar(p -> true));
	}

	/** Espera n pedidos entrarem na falsa (true se chegaram em 10 s). */
	public static boolean nuvemAguardar(int n) {
		var r = NUVEM_RETENCAO.get();
		return r != null && r.aguardarEntradas(n);
	}

	public static int nuvemEntradas() {
		var r = NUVEM_RETENCAO.get();
		return r == null ? 0 : r.entradas();
	}

	public static void nuvemLiberar() {
		var r = NUVEM_RETENCAO.get();
		if (r != null) {
			r.liberar();
		}
	}
}
