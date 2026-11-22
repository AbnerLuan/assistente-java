package br.com.confirmia.assistente.atendimento;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import tools.jackson.databind.json.JsonMapper;

/**
 * A empresa falsa do contrato v1 (spec 13a, D17): um servidor HTTP no loopback, único por JVM, que faz o papel do endpoint
 * {@code POST /v1/responder}. Padrão: responde {@code responder} com uma mensagem e o pedido_id do pedido. Cada teste a
 * reprograma (corpo, status, atraso, silêncio, corpo em pedaços, redirecionamento, conexão cortada) e a zera no BeforeEach.
 */
public final class EmpresaFalsa {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static EmpresaFalsa unica;

	public static synchronized EmpresaFalsa compartilhada() {
		if (unica == null) {
			unica = new EmpresaFalsa();
		}
		return unica;
	}

	private final ServidorFalso servidor = new ServidorFalso(false, null);

	private EmpresaFalsa() {
		zerar();
	}

	public String url() {
		return servidor.url();
	}

	public int porta() {
		return servidor.porta();
	}

	public void zerar() {
		servidor.zerar();
		padrao();
	}

	public List<ServidorFalso.Requisicao> pedidos() {
		return servidor.pedidos();
	}

	public int quantos() {
		return servidor.pedidos().size();
	}

	public int maximoSimultaneo() {
		return servidor.maximoSimultaneo();
	}

	/** O corpo JSON de cada pedido recebido. */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> pedidosJson() {
		var l = new ArrayList<Map<String, Object>>();
		for (var p : servidor.pedidos()) {
			l.add(JSON.readValue(p.corpo(), Map.class));
		}
		return l;
	}

	public void acao(ServidorFalso.Acao acao) {
		servidor.acao(acao);
	}

	public static String idDoPedido(ServidorFalso.Requisicao p) {
		try {
			return String.valueOf(JSON.readTree(p.corpo()).path("pedido_id").asString());
		}
		catch (RuntimeException ilegivel) {
			return "";
		}
	}

	/** O corpo válido do contrato: pedido_id, ação e (conforme a ação) mensagens ou motivo. */
	public static String corpo(String pedidoId, String acao, Map<String, Object> extra) {
		var c = new LinkedHashMap<String, Object>();
		c.put("pedido_id", pedidoId);
		c.put("acao", acao);
		if ("responder".equals(acao)) {
			c.put("mensagens", List.of("Olá! Já vejo isso para você."));
		}
		else {
			c.put("motivo", "motivo de teste");
		}
		c.putAll(extra);
		return JSON.writeValueAsString(c);
	}

	public void padrao() {
		responderCom(p -> corpo(idDoPedido(p), "responder", Map.of()));
	}

	/** 200 com o corpo que a função devolve a partir do pedido recebido. */
	public void responderCom(Function<ServidorFalso.Requisicao, String> corpo) {
		servidor.acao(t -> t.responder(200, corpo.apply(t.pedido)));
	}

	/** 200 com o texto fixo; "PID" vira o pedido_id. */
	public void corpoBruto(String texto) {
		responderCom(p -> texto.replace("PID", idDoPedido(p)));
	}

	public void status(int status) {
		servidor.acao(t -> t.responder(status, "{\"corpo\":\"nao deve ser lido\"}"));
	}

	public void redirecionar(int status, String destino) {
		servidor.acao(t -> t.redirecionar(status, destino));
	}

	public void silencio() {
		servidor.acao(t -> t.calar(30));
	}

	public void atrasar(long ms, ServidorFalso.Acao depois) {
		servidor.acao(t -> {
			Thread.sleep(ms);
			depois.tratar(t);
		});
	}

	public void cortarNoMeio() {
		servidor.acao(t -> t.cortarNoMeio(1000, "{\"pedido_id\"".getBytes(StandardCharsets.UTF_8)));
	}

	/** Corpo em pedaços; devolve, em {@code pedacos[0]}, quantos a falsa conseguiu escrever antes de o cliente fechar. */
	public void gotejar(byte[] corpo, int tamanho, long intervaloMs, int[] pedacos) {
		gotejar(200, corpo, tamanho, intervaloMs, pedacos);
	}

	public void gotejar(int status, byte[] corpo, int tamanho, long intervaloMs, int[] pedacos) {
		servidor.acao(t -> pedacos[0] = t.gotejar(status, corpo, tamanho, intervaloMs));
	}
}
