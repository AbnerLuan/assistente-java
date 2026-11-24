package br.com.confirmia.assistente.atendimento;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O texto de erro que vai ao painel (rotas.py:923-925): primeiro o gateway, depois o endpoint tiram a credencial, inteira ou em
 * pedaço, e só então o corte em 300 pontos de código (o corte nunca deixa um pedaço da credencial no fim).
 */
@Component
@NoPerfilAtendimento
public class ErroParaOPainel {

	public static final int LIMITE_TEXTO_ERRO = 300;

	private final ClienteDoEndpoint endpoint;
	private final ClienteDoGateway gateway;

	ErroParaOPainel(ClienteDoEndpoint endpoint, ClienteDoGateway gateway) {
		this.endpoint = endpoint;
		this.gateway = gateway;
	}

	public String de(String texto) {
		String limpo = gateway.semSegredo(endpoint.semSegredo(texto));
		return limpo.codePointCount(0, limpo.length()) <= LIMITE_TEXTO_ERRO ? limpo
				: limpo.substring(0, limpo.offsetByCodePoints(0, LIMITE_TEXTO_ERRO));
	}
}
