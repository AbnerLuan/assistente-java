package br.com.confirmia.assistente.numeros.evolution;

import java.time.Duration;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;

/**
 * O cliente HTTP da Evolution, parecido com o `httpx.AsyncClient(timeout=...)` aberto a cada chamada do Python: um
 * pedido por chamada (sem retentativa automática), uma conexão nova para cada pedido (nenhuma é reaproveitada),
 * sem seguir redirect, e o mesmo timeout para conectar e para cada leitura da resposta.
 */
public final class ClienteHttp {

	private ClienteHttp() {
	}

	public static CloseableHttpClient criar(Duration timeout) {
		var tempo = Timeout.ofMilliseconds(timeout.toMillis());
		var conexoes = PoolingHttpClientConnectionManagerBuilder.create()
			.setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(tempo).setSocketTimeout(tempo).build())
			.build();
		return HttpClients.custom()
			.setConnectionManager(conexoes)
			.disableAutomaticRetries()
			.disableRedirectHandling()
			.setConnectionReuseStrategy((pedido, resposta, contexto) -> false)
			.setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(tempo).setConnectionRequestTimeout(tempo).build())
			.build();
	}
}
