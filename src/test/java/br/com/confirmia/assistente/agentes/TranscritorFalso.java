package br.com.confirmia.assistente.agentes;

import java.nio.charset.StandardCharsets;
import java.util.List;

import br.com.confirmia.assistente.agentes.ServidorLoopback.Pedido;
import br.com.confirmia.assistente.agentes.ServidorLoopback.Resp;

/** O transcritor lateral (D12) no loopback: {@code POST /transcrever} (corpo application/octet-stream) e {@code GET /saude}. */
final class TranscritorFalso {

	private static TranscritorFalso unico;

	static synchronized TranscritorFalso compartilhado() {
		if (unico == null) {
			unico = new TranscritorFalso();
		}
		return unico;
	}

	private final ServidorLoopback servidor;
	private volatile Resp resposta;

	private TranscritorFalso() {
		servidor = new ServidorLoopback("transcritor-falso", this::tratar);
		devolver("transcrição sintética");
	}

	String url() {
		return servidor.url();
	}

	void zerar() {
		servidor.zerar();
		devolver("transcrição sintética");
	}

	void devolver(String texto) {
		resposta = Resp.json(200, ServidorLoopback.JSON.writeValueAsString(java.util.Map.of("texto", texto)));
	}

	void responder(int status, String corpo) {
		resposta = Resp.json(status, corpo);
	}

	void silencio() {
		resposta = Resp.silencio();
	}

	List<Pedido> pedidos() {
		return servidor.pedidos().stream().filter(p -> "/transcrever".equals(p.caminho())).toList();
	}

	private Resp tratar(Pedido p) {
		if ("/saude".equals(p.caminho())) {
			return Resp.json(200, "{\"ok\":true}");
		}
		if (!"POST".equals(p.metodo()) || !"/transcrever".equals(p.caminho())) {
			return new Resp(404, java.util.Map.of(), "nao".getBytes(StandardCharsets.UTF_8), ServidorLoopback.Modo.NORMAL);
		}
		return resposta;
	}
}
