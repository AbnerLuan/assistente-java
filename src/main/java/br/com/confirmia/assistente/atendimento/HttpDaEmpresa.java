package br.com.confirmia.assistente.atendimento;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.io.ModalCloseable;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;
import br.com.confirmia.assistente.nucleo.PrazoTotal;
import br.com.confirmia.assistente.servicos.NomesDeExcecaoHttpx;

/**
 * O cliente HTTP da empresa (D5), como o {@code httpx.AsyncClient} aberto a cada chamada: um cliente novo por pedido (nenhuma conexão
 * reaproveitada), sem seguir redirecionamento, sem retry automático, o corpo lido em streaming até o teto de 256 KiB (e só o do status 200)
 * e os timeouts por etapa (conexão e leitura). O HTTPS usa o {@link TlsDaEmpresa} (certificado verificado, com o nome do host).
 */
@Component
@NoPerfilAtendimento
class HttpDaEmpresa {

	/** {@code endpoint.LIMITE_CORPO}. */
	static final int LIMITE_CORPO = 256 * 1024;

	/** O {@code _CorpoGrande}: passou do teto, a leitura parou. */
	static final class CorpoGrande extends IOException {

		CorpoGrande() {
			super("corpo acima do teto");
		}
	}

	record Resposta(int status, byte[] corpo) {
	}

	/** O que o httpx separa em ConnectError, ConnectTimeout, os outros timeouts e o resto do HTTPError. */
	enum Falha {
		CONNECT_ERROR, CONNECT_TIMEOUT, TIMEOUT, OUTRA
	}

	/** A chamada em curso, para cancelar de outra thread: o HttpClient bloqueante só para com {@code abort()}. */
	static final class Cancelavel {

		private HttpPost atual;
		private boolean cancelado;

		/** Cancelamento da chamada inteira (permanente): aborta a atual e as próximas. */
		synchronized void cancelar() {
			cancelado = true;
			if (atual != null) {
				atual.abort();
			}
		}

		/** Estouro do prazo de uma etapa: aborta só o pedido em curso. */
		synchronized void abortarAtual() {
			if (atual != null) {
				atual.abort();
			}
		}

		synchronized boolean cancelado() {
			return cancelado;
		}

		synchronized void registrar(HttpPost pedido) {
			atual = pedido;
			if (cancelado) {
				pedido.abort();
			}
		}
	}

	private final TlsDaEmpresa tls;

	HttpDaEmpresa(TlsDaEmpresa tls) {
		this.tls = tls;
	}

	/** Classifica a falha como o httpx; null para o que não é erro de rede (vira "interno" em quem chama). */
	static Falha classificar(Throwable erro) {
		if (!(erro instanceof IOException)) {
			return null;
		}
		return switch (NomesDeExcecaoHttpx.de(erro)) {
			case "ConnectError" -> Falha.CONNECT_ERROR;
			case "ConnectTimeout" -> Falha.CONNECT_TIMEOUT;
			case "ReadTimeout", "WriteTimeout", "PoolTimeout", "TimeoutError" -> Falha.TIMEOUT;
			default -> Falha.OUTRA;
		};
	}

	private CloseableHttpClient criar(boolean https, Duration conexao, Duration leitura) {
		var tempo = Timeout.ofMilliseconds(leitura.toMillis());
		var construtor = PoolingHttpClientConnectionManagerBuilder.create().setDefaultConnectionConfig(
				ConnectionConfig.custom().setConnectTimeout(Timeout.ofMilliseconds(conexao.toMillis())).setSocketTimeout(tempo).build());
		if (https) {
			construtor.setTlsSocketStrategy(new DefaultClientTlsStrategy(tls.contexto()));
		}
		return HttpClients.custom().setConnectionManager(construtor.build()).disableAutomaticRetries().disableRedirectHandling()
			.setConnectionReuseStrategy((pedido, resposta, contexto) -> false)
			.setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(tempo).setConnectionRequestTimeout(tempo).build()).build();
	}

	/**
	 * Status e corpo, lido em streaming: acima do limite para de ler ({@link CorpoGrande}). O corpo de um status diferente de 200 não
	 * interessa e nem é lido. IOException: a falha de rede (classificada por {@link #classificar}); {@link CancellationException} se a
	 * chamada foi cancelada.
	 */
	Resposta post(String url, byte[] corpo, Map<String, String> cabecalhos, Duration conexao, Duration leitura, Cancelavel cancelavel)
			throws IOException {
		var pedido = new HttpPost(URI.create(url));
		cabecalhos.forEach(pedido::setHeader);
		pedido.setEntity(new ByteArrayEntity(corpo, null));
		cancelavel.registrar(pedido);
		ClassicHttpResponse resposta = null;
		var http = criar(url.startsWith("https:"), conexao, leitura);
		try {
			resposta = http.executeOpen(null, pedido, null);
			if (resposta.getCode() != 200) {
				return new Resposta(resposta.getCode(), new byte[0]);
			}
			var dados = new ByteArrayOutputStream();
			if (resposta.getEntity() != null) {
				InputStream conteudo = resposta.getEntity().getContent();
				byte[] pedaco = new byte[1024];
				int lidos;
				while ((lidos = conteudo.read(pedaco)) >= 0) {
					dados.write(pedaco, 0, lidos);
					if (dados.size() > LIMITE_CORPO) {
						throw new CorpoGrande();
					}
				}
			}
			return new Resposta(resposta.getCode(), dados.toByteArray());
		}
		catch (IOException semResposta) {
			if (cancelavel.cancelado()) {
				throw new CancellationException("chamada à empresa cancelada");
			}
			throw semResposta;
		}
		finally {
			// Fecha de uma vez: o fechamento normal LERIA o resto do corpo (e o corpo de um status diferente de 200 nem é lido)
			if (resposta instanceof ModalCloseable fechavel) {
				fechavel.close(CloseMode.IMMEDIATE);
			}
			http.close(CloseMode.IMMEDIATE);
		}
	}

	/** O {@code _post} do gateway: o {@link #post} com o prazo da etapa; estourar vira o ReadTimeout ({@link SocketTimeoutException}). */
	Resposta postarComPrazo(String url, byte[] corpo, Map<String, String> cabecalhos, Duration conexao, Duration leitura, Duration etapa,
			Cancelavel cancelavel) throws IOException {
		try {
			return PrazoTotal.executar(etapa, () -> post(url, corpo, cabecalhos, conexao, leitura, cancelavel), cancelavel::abortarAtual);
		}
		catch (TimeoutException estourou) {
			throw new SocketTimeoutException("prazo da etapa");
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
			throw new CancellationException("chamada à empresa interrompida");
		}
		catch (IOException | RuntimeException erro) {
			throw erro;
		}
		catch (Exception outra) {
			throw new IllegalStateException("falha inesperada (" + outra.getClass().getSimpleName() + ")");
		}
	}
}
