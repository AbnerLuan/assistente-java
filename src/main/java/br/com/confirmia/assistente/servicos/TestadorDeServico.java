package br.com.confirmia.assistente.servicos;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.PrazoTotal;
import br.com.confirmia.assistente.nucleo.PythonTexto;
import br.com.confirmia.assistente.nucleo.RedeSegura;
import br.com.confirmia.assistente.numeros.evolution.ClienteHttp;
import jakarta.annotation.PreDestroy;

/**
 * {@code roteamento.testar_servico} (:183-229): manda um ping ao serviço, ativo ou não, e devolve o que ele respondeu. O
 * reply nunca vai ao WhatsApp e nada é gravado. POST sem seguir redirecionamento e sem retry, com prazo TOTAL de 10 s; o
 * corpo vem truncado em 4000 pontos de código; o {@code tempo_ms} é monotônico. Em exceção, {@code erro} é só o nome do
 * tipo (o dos httpx, por {@link NomesDeExcecaoHttpx}): a mensagem e os cabeçalhos nunca vão para a resposta nem para o log.
 */
@Component
class TestadorDeServico {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final Duration PRAZO = Duration.ofSeconds(10);
	private static final int LIMITE_DO_CORPO = 4000;
	/** 4000 pontos de código cabem em 16000 bytes; um pouco mais, para o corte nunca cair antes do 4000º. */
	private static final int BYTES_LIDOS = 16 * LIMITE_DO_CORPO + 8;

	private final RedeSegura redeSegura;
	private final Clock relogio;
	// Os tempos de conexão e de leitura ficam acima dos 10 s: quem vence é sempre o prazo total (TimeoutError)
	private final CloseableHttpClient http = ClienteHttp.criar(PRAZO.plusSeconds(2));

	TestadorDeServico(RedeSegura redeSegura, Clock relogio) {
		this.redeSegura = redeSegura;
		this.relogio = relogio;
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	private record Resposta(int status, String corpo) {
	}

	/** {@code headers} só é lido dentro do try, como o Python (um headers_json corrompido vira {@code erro}). */
	Map<String, Object> testar(String nome, String url, Callable<Map<String, String>> headers, boolean permiteInterno) {
		long inicio = System.nanoTime();
		Resposta resposta;
		try {
			Map<String, String> cabecalhos = headers.call();
			var recusa = redeSegura.conferirPedido(url, permiteInterno);
			if (recusa.isPresent()) {
				log.warn("Teste do serviço {} recusado: {}", PythonTexto.repr(nome), recusa.get().name().toLowerCase());
				return saida(false, null, inicio, null, recusa.get().mensagem());
			}
			resposta = chamar(url, cabecalhos);
		}
		catch (Exception falha) {
			String tipo = NomesDeExcecaoHttpx.de(falha);
			// Só o tipo: a mensagem e o traceback podem trazer os cabeçalhos
			log.warn("Teste do serviço {} falhou: {}", PythonTexto.repr(nome), tipo);
			return saida(false, null, inicio, null, tipo);
		}
		return saida(resposta.status() >= 200 && resposta.status() < 300, resposta.status(), inicio, resposta.corpo(), null);
	}

	private Resposta chamar(String url, Map<String, String> cabecalhos) throws Exception {
		var pedido = new HttpPost(URI.create(url));
		pedido.setEntity(new ByteArrayEntity(ping().getBytes(StandardCharsets.UTF_8), ContentType.create("application/json")));
		cabecalhos.forEach(pedido::setHeader);
		return PrazoTotal.executar(PRAZO, () -> executar(pedido), pedido::abort);
	}

	private Resposta executar(HttpPost pedido) throws IOException {
		try (var resposta = http.executeOpen(null, pedido, null)) {
			int status = resposta.getCode();
			if (resposta.getEntity() == null) {
				return new Resposta(status, "");
			}
			byte[] bytes;
			try (var conteudo = resposta.getEntity().getContent()) {
				bytes = conteudo.readNBytes(BYTES_LIDOS);
			}
			String texto = new String(bytes, charsetDe(resposta.getFirstHeader("Content-Type")));
			int pontos = PythonTexto.tamanho(texto);
			if (pontos > LIMITE_DO_CORPO) {
				texto = texto.substring(0, texto.offsetByCodePoints(0, LIMITE_DO_CORPO));
			}
			return new Resposta(status, texto);
		}
	}

	/** O corpo do ping do Python, compacto como o {@code json=} do httpx 0.28, com o timestamp do Clock. */
	private String ping() {
		return "{\"tipo\":\"ping\",\"jid\":null,\"tipo_jid\":null,\"autor_jid\":null,\"autor_nome\":null,"
				+ "\"texto\":\"ping\",\"mensagem_id\":null,\"timestamp\":" + relogio.instant().getEpochSecond() + "}";
	}

	private static Charset charsetDe(Header tipo) {
		if (tipo != null) {
			try {
				Charset c = ContentType.parse(tipo.getValue()).getCharset();
				if (c != null) {
					return c;
				}
			}
			catch (RuntimeException invalido) {
				// charset desconhecido: UTF-8, como o padrão do httpx
			}
		}
		return StandardCharsets.UTF_8;
	}

	private static Map<String, Object> saida(boolean ok, Integer status, long inicio, String corpo, String erro) {
		var mapa = new LinkedHashMap<String, Object>();
		mapa.put("ok", ok);
		mapa.put("status", status);
		mapa.put("tempo_ms", Math.round((System.nanoTime() - inicio) / 1_000_000.0));
		mapa.put("corpo", corpo);
		mapa.put("erro", erro);
		return mapa;
	}
}
