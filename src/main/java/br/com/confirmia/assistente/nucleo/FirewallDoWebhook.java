package br.com.confirmia.assistente.nucleo;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.firewall.FirewalledRequest;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.StrictHttpFirewall;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * O firewall estrito do Spring Security barra com 400, antes do controller, caminhos com ";", "%00" ou fora do ASCII.
 * No webhook, qualquer texto na instância e no token tem de dar a recusa de sempre (401 {"ok": false}), como no
 * FastAPI (CA03.1, CA03.14); quem autentica ali é o token da URL, não o caminho. O resto da aplicação segue no
 * firewall estrito.
 */
@Configuration
class FirewallDoWebhook {

	@Bean
	HttpFirewall firewall() {
		HttpFirewall estrito = new StrictHttpFirewall();
		return new HttpFirewall() {

			@Override
			public FirewalledRequest getFirewalledRequest(HttpServletRequest request) {
				if (doWebhook(request)) {
					return new FirewalledRequest(request) {

						@Override
						public void reset() {
						}
					};
				}
				return estrito.getFirewalledRequest(request);
			}

			@Override
			public HttpServletResponse getFirewalledResponse(HttpServletResponse response) {
				return estrito.getFirewalledResponse(response);
			}
		};
	}

	private static boolean doWebhook(HttpServletRequest request) {
		String uri = request.getRequestURI();
		// O callback do gateway (spec 13a, D13) também: ";", "%00", "%2F" e não-ASCII no caminho dão o 404/405 do Starlette, não o 400 do firewall
		return uri != null && (uri.equals("/webhook") || uri.startsWith("/webhook/evolution/") || uri.startsWith("/gateway/"));
	}
}
