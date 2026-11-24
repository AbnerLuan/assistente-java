package br.com.confirmia.assistente.canal;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;

/**
 * Os pedidos HTTP à Evolution: a {@code apikey} vai só no header, e a resposta volta com o status e os bytes (sem seguir
 * redirecionamento nem tentar de novo, que é do cliente). Guarda o pedido em curso de cada thread para o envio em massa
 * poder abortá-lo ao cancelar.
 */
final class PedidosDaEvolution {

	/** O que a Evolution respondeu. */
	record Resposta(int status, byte[] corpo) {
	}

	/** A Evolution respondeu fora de 2xx (3xx também é recusa: ninguém segue redirecionamento). */
	static final class StatusRecusado extends RuntimeException {

		final int status;

		StatusRecusado(int status) {
			super("A Evolution respondeu " + status);
			this.status = status;
		}
	}

	private final String chave;
	private final Map<Thread, AtomicReference<HttpPost>> emCurso = new ConcurrentHashMap<>();

	PedidosDaEvolution(String chave) {
		this.chave = chave;
	}

	/** POST sem teto de leitura. {@code atual}, se dado, passa a apontar o pedido para quem quiser abortá-lo. */
	Resposta postar(CloseableHttpClient http, String url, String json, AtomicReference<HttpPost> atual) throws IOException {
		return http.execute(pedido(url, json, atual), r -> {
			if (r.getEntity() == null) {
				return new Resposta(r.getCode(), new byte[0]);
			}
			try (var conteudo = r.getEntity().getContent()) {
				return new Resposta(r.getCode(), conteudo.readAllBytes());
			}
		});
	}

	/** POST lendo no máximo {@code teto + 1} bytes: quem chama confere se o corpo passou do teto. */
	Resposta postarComTeto(CloseableHttpClient http, String url, String json, int teto) throws IOException {
		return http.execute(pedido(url, json, null), r -> {
			if (r.getEntity() == null) {
				return new Resposta(r.getCode(), new byte[0]);
			}
			try (var conteudo = r.getEntity().getContent()) {
				return new Resposta(r.getCode(), conteudo.readNBytes(teto + 1));
			}
		});
	}

	/** Como {@link #postar}, deixando o pedido à vista de {@link #abortarPedidoDe}: o envio em massa o aborta ao cancelar. */
	Resposta postarRegistrado(CloseableHttpClient http, String url, String json) throws IOException {
		var atual = new AtomicReference<HttpPost>();
		emCurso.put(Thread.currentThread(), atual);
		try {
			return postar(http, url, json, atual);
		}
		finally {
			emCurso.remove(Thread.currentThread());
		}
	}

	Resposta obter(CloseableHttpClient http, String url) throws IOException {
		var pedido = new HttpGet(url);
		pedido.addHeader("apikey", chave);
		return http.execute(pedido, resp -> new Resposta(resp.getCode(),
				resp.getEntity() == null ? new byte[0] : EntityUtils.toByteArray(resp.getEntity())));
	}

	/** Aborta o pedido que a thread tem em curso, se houver (a thread já deve ter sido interrompida). */
	void abortarPedidoDe(Thread thread) {
		var atual = emCurso.get(thread);
		var pedido = atual == null ? null : atual.get();
		if (pedido != null) {
			pedido.abort();
		}
	}

	static void exigirSucesso(Resposta r) {
		if (r.status() < 200 || r.status() >= 300) {
			throw new StatusRecusado(r.status());
		}
	}

	private HttpPost pedido(String url, String json, AtomicReference<HttpPost> atual) {
		var pedido = new HttpPost(url);
		pedido.addHeader("apikey", chave);
		pedido.setEntity(new StringEntity(json, ContentType.APPLICATION_JSON));
		if (atual != null) {
			atual.set(pedido);
		}
		return pedido;
	}
}
