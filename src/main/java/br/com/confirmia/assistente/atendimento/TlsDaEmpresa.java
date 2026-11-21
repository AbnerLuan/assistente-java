package br.com.confirmia.assistente.atendimento;

import javax.net.ssl.SSLContext;

/** O {@link SSLContext} do cliente da empresa (D7): em produção o padrão do sistema; os testes confiam só no certificado sintético. */
public interface TlsDaEmpresa {

	SSLContext contexto();
}
