package br.com.confirmia.assistente.atendimento;

import java.io.IOException;

import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ValveBase;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

import jakarta.servlet.ServletException;

/**
 * No Starlette, {@code %2F}, {@code %00}, "//" e não-ASCII no caminho de {@code /gateway/retorno} são só um caminho que não casa: 404 (ou 405),
 * nunca 400 (D13). O Tomcat recusa esses caminhos antes de qualquer filtro; este valve troca o 400 dele, só para esse prefixo, pelo 404 JSON.
 */
@Component
@NoPerfilAtendimento
class TomcatDoRetorno implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

	@Override
	public void customize(TomcatServletWebServerFactory fabrica) {
		fabrica.addConnectorCustomizers(conector -> conector.setEncodedSolidusHandling("passthrough"));
		fabrica.addEngineValves(new ValveBase(true) {

			@Override
			public void invoke(Request pedido, Response resposta) throws IOException, ServletException {
				getNext().invoke(pedido, resposta);
				String uri = pedido.getRequestURI();
				if (resposta.getStatus() == 400 && uri != null && uri.startsWith("/gateway/retorno") && !resposta.isCommitted()) {
					resposta.reset();
					resposta.setStatus(404);
					resposta.setContentType("application/json");
					byte[] corpo = "{\"detail\":\"Not Found\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
					resposta.setContentLength(corpo.length);
					resposta.getOutputStream().write(corpo);
				}
			}
		});
	}
}
