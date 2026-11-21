package br.com.confirmia.assistente.numeros.evolution;

import java.time.Duration;

import org.apache.hc.client5.http.DnsResolver;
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
		return criar(timeout, 0);
	}

	/** Com {@code maxConexoes} > 0, o pool aceita tantas conexões (por rota e no total), como os 100 do httpx. */
	public static CloseableHttpClient criar(Duration timeout, int maxConexoes) {
		return criar(timeout, maxConexoes, null);
	}

	/** Com {@code dns} não nulo, o nome do host é resolvido por ele (os testes trocam o DNS por uma tabela). */
	public static CloseableHttpClient criar(Duration timeout, int maxConexoes, DnsResolver dns) {
		return criar(timeout, timeout, maxConexoes, dns);
	}

	/** Com o timeout de conexão à parte (o do cliente da IA na nuvem: 10 s de conexão, o resto por leitura). */
	public static CloseableHttpClient criar(Duration timeout, Duration conexao, int maxConexoes, DnsResolver dns) {
		var tempo = Timeout.ofMilliseconds(timeout.toMillis());
		var construtor = PoolingHttpClientConnectionManagerBuilder.create().setDefaultConnectionConfig(ConnectionConfig.custom()
			.setConnectTimeout(Timeout.ofMilliseconds(conexao.toMillis())).setSocketTimeout(tempo).build());
		if (dns != null) {
			construtor.setDnsResolver(dns);
		}
		if (maxConexoes > 0) {
			construtor.setMaxConnTotal(maxConexoes).setMaxConnPerRoute(maxConexoes);
		}
		var conexoes = construtor.build();
		return HttpClients.custom()
			.setConnectionManager(conexoes)
			.disableAutomaticRetries()
			.disableRedirectHandling()
			.setConnectionReuseStrategy((pedido, resposta, contexto) -> false)
			.setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(tempo).setConnectionRequestTimeout(tempo).build())
			.build();
	}
}
