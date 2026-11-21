package br.com.confirmia.assistente.atendimento;

import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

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
		// O 400 que o Tomcat dá a um caminho que ele recusa (%00) passa pelo valve de erro do host: aqui vira o 404 do Starlette
		fabrica.addContextCustomizers(contexto -> {
			if (contexto.getParent() instanceof org.apache.catalina.core.StandardHost host) {
				host.setErrorReportValveClass(ErroDoRetorno.class.getName());
			}
		});
	}

	/** Troca o corpo do 400 do Tomcat por {@code {"detail":"Not Found"}} com status 404, só para {@code /gateway/retorno*}. */
	public static class ErroDoRetorno extends ErrorReportValve {

		/** Como o endurecimento do Spring Boot: nenhuma pilha nem versão do servidor nas páginas de erro. */
		public ErroDoRetorno() {
			setShowReport(false);
			setShowServerInfo(false);
		}

		@Override
		protected void report(Request pedido, Response resposta, Throwable erro) {
			String uri = pedido.getRequestURI();
			if (resposta.getStatus() == 400 && uri != null && uri.startsWith("/gateway/retorno")) {
				try {
					resposta.setStatus(404);
					resposta.setContentType("application/json");
					byte[] corpo = "{\"detail\":\"Not Found\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
					resposta.setContentLength(corpo.length);
					resposta.getOutputStream().write(corpo);
				}
				catch (java.io.IOException semResposta) {
					// o cliente foi embora
				}
				return;
			}
			super.report(pedido, resposta, erro);
		}
	}
}
