package br.com.confirmia.assistente.atendimento;

/**
 * A configuração da empresa lida na subida (D3/D4): o endpoint v1 (endpoint.py) e o gateway (gateway.py). Carrega segredos (a credencial
 * do v1, client id e secret, chave e token de retorno): o {@code toString} nunca os mostra, e nenhum campo vai para log, resposta ou
 * mensagem de exceção.
 */
public record ConfigDaEmpresa(String modo, String urlLlm, String authCabecalho, String authValor, int concorrencia, String gatewayUrl,
		String clientId, String clientSecret, byte[] chave, String chaveB64, String retornoToken, String urlPublica) {

	public static final String SINCRONO = "sincrono";
	public static final String GATEWAY = "gateway";

	/** {@code gateway.ativo()}. */
	public boolean gateway() {
		return GATEWAY.equals(modo);
	}

	@Override
	public String toString() {
		return "ConfigDaEmpresa[modo=" + modo + ", concorrencia=" + concorrencia + ", endpointConfigurado=" + !urlLlm.isEmpty() + "]";
	}

	@Override
	public boolean equals(Object outro) {
		return this == outro;
	}

	@Override
	public int hashCode() {
		return System.identityHashCode(this);
	}
}
