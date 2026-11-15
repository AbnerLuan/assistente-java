package br.com.confirmia.assistente.numeros.evolution;

/**
 * O HttpClient do JDK refaz sozinho um GET cuja conexão caiu sem resposta (até 5 vezes) e um connect recusado. O Python
 * (httpx) faz um pedido só, e a spec 02 exige "sem retry": um pedido por chamada. As propriedades são lidas uma vez,
 * quando o primeiro pedido roda, por isso são fixadas antes de qualquer cliente existir.
 */
final class SemRetentativa {

	private SemRetentativa() {
	}

	/** retrylimit=1: o primeiro pedido vale e qualquer nova tentativa já passa do limite. */
	static void garantir() {
		System.setProperty("jdk.httpclient.redirects.retrylimit", "1");
		System.setProperty("jdk.httpclient.disableRetryConnect", "true");
	}
}
