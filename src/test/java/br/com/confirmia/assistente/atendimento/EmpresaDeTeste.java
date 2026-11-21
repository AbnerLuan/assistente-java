package br.com.confirmia.assistente.atendimento;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.nucleo.Monotonico;
import tools.jackson.databind.json.JsonMapper;

/**
 * O encaixe da spec 13 (D3/D4) nos testes: faz o papel da fixture {@code empresa} do Python (spec 05) sem cliente HTTP. Guarda os
 * pedidos recebidos e devolve, por roteiro, um CORPO (bytes) que passa pelo {@link ContratoDaResposta#validar}, como faria o
 * endpoint, ou um erro de transporte (timeout, conexao, http_4xx, http_5xx, ...). Pode ficar pendurado até ser liberado.
 */
public class EmpresaDeTeste implements EmpresaDoAtendimento {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** O que o roteiro devolve: um corpo 200 a validar, um erro de transporte, ou uma exceção do provedor. */
	public record Saida(byte[] corpo, String erro, Integer httpStatus, RuntimeException excecao) {

		public static Saida corpo(String texto) {
			return new Saida(texto.getBytes(StandardCharsets.UTF_8), null, 200, null);
		}

		public static Saida erro(String erro, Integer httpStatus) {
			return new Saida(null, erro, httpStatus, null);
		}

		public static Saida explode(RuntimeException excecao) {
			return new Saida(null, null, null, excecao);
		}
	}

	public volatile boolean configurado = true;
	public volatile boolean gateway = false;
	/** O relógio monotônico do teste: a duracao_ms é medida como o endpoint do Python mede (set pela base). */
	public volatile Monotonico monotonico;
	/** O que o roteiro faz com cada pedido (padrão: responder com uma mensagem). */
	public volatile Function<Map<String, Object>, Saida> handler = resposta("responder", Map.of());
	/** Se não nulo, cada chamada espera este latch ANTES de responder (o "pendurado" do Python). */
	public volatile CountDownLatch pendurado;
	private final AtomicInteger entradas = new AtomicInteger();
	private final List<Map<String, Object>> recebidos = new CopyOnWriteArrayList<>();
	private final List<Long> conversasRecebidas = new CopyOnWriteArrayList<>();
	private final AtomicInteger emCurso = new AtomicInteger();
	private final AtomicInteger maxEmCurso = new AtomicInteger();

	/** Volta ao estado inicial (chamado no BeforeEach da base). */
	public void zerar() {
		configurado = true;
		gateway = false;
		handler = resposta("responder", Map.of());
		var p = pendurado;
		pendurado = null;
		if (p != null) {
			p.countDown();
		}
		entradas.set(0);
		recebidos.clear();
		conversasRecebidas.clear();
		emCurso.set(0);
		maxEmCurso.set(0);
	}

	/** O handler que devolve a ação com o pedido_id do pedido (a função {@code resposta} do Python). */
	public static Function<Map<String, Object>, Saida> resposta(String acao, Map<String, Object> campos) {
		return pedido -> {
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("pedido_id", pedido.get("pedido_id"));
			corpo.put("acao", acao);
			if ("responder".equals(acao)) {
				corpo.put("mensagens", List.of("Olá! Já vejo isso para você."));
			}
			else if ("nao_responder".equals(acao) || "transferir".equals(acao)) {
				corpo.put("motivo", "motivo de teste");
			}
			corpo.putAll(campos);
			return Saida.corpo(JSON.writeValueAsString(corpo));
		};
	}

	/** Um corpo bruto, com PID trocado pelo pedido_id. */
	public static Function<Map<String, Object>, Saida> corpoBruto(String texto) {
		return pedido -> Saida.corpo(texto.replace("PID", String.valueOf(pedido.get("pedido_id"))));
	}

	public static Function<Map<String, Object>, Saida> erro(String erro, Integer httpStatus) {
		return pedido -> Saida.erro(erro, httpStatus);
	}

	public void responder(String acao, Map<String, Object> campos) {
		handler = resposta(acao, campos);
	}

	/** Os pedidos recebidos (cópias profundas do JSON, na ordem). */
	public List<Map<String, Object>> pedidos() {
		return new ArrayList<>(recebidos);
	}

	public List<Long> conversas() {
		return new ArrayList<>(conversasRecebidas);
	}

	public int quantos() {
		return recebidos.size();
	}

	/** Quantas chamadas entraram (inclusive as penduradas). */
	public int entradas() {
		return entradas.get();
	}

	public int maximoSimultaneo() {
		return maxEmCurso.get();
	}

	/** Pendura as próximas chamadas até {@link #liberar()}. */
	public CountDownLatch pendurar() {
		var l = new CountDownLatch(1);
		pendurado = l;
		return l;
	}

	public void liberar() {
		var l = pendurado;
		if (l != null) {
			l.countDown();
		}
	}

	public boolean aguardarEntradas(int n) {
		long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (System.nanoTime() < limite) {
			if (entradas.get() >= n) {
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
		return entradas.get() >= n;
	}

	@Override
	public boolean configurado() {
		return configurado;
	}

	@Override
	public boolean gatewayAtivo() {
		return gateway;
	}

	@Override
	public String transporte() {
		return gateway ? "gateway" : "sincrono";
	}

	@Override
	public Resultado chamar(Map<String, Object> pedido, long conversaId) {
		recebidos.add(copiar(pedido));
		conversasRecebidas.add(conversaId);
		entradas.incrementAndGet();
		long inicio = monotonico == null ? 0 : monotonico.nanos();
		int agora = emCurso.incrementAndGet();
		maxEmCurso.accumulateAndGet(agora, Math::max);
		try {
			var espera = pendurado;
			if (espera != null) {
				try {
					if (!espera.await(40, TimeUnit.SECONDS)) {
						throw new IllegalStateException("EmpresaDeTeste pendurada e nunca liberada (teste travado)");
					}
				}
				catch (InterruptedException interrompida) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException(interrompida);
				}
			}
			Saida saida = handler.apply(pedido);
			if (saida.excecao() != null) {
				throw saida.excecao();
			}
			Resultado r;
			if (saida.corpo() != null) {
				r = ContratoDaResposta.validar(saida.corpo(), String.valueOf(pedido.get("pedido_id"))).comHttp(200);
			}
			else {
				r = Resultado.comErro(saida.erro());
				r = saida.httpStatus() == null ? r : r.comHttp(saida.httpStatus());
			}
			long fim = monotonico == null ? 0 : monotonico.nanos();
			return r.comDuracao((int) Math.rint((fim - inicio) / 1e6));
		}
		finally {
			emCurso.decrementAndGet();
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> copiar(Map<String, Object> pedido) {
		return JSON.readValue(JSON.writeValueAsString(pedido), Map.class);
	}
}
