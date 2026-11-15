package br.com.confirmia.assistente.webhook;

import java.io.IOException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * No Starlette, ";" no caminho é texto comum do segmento: o token nunca confere e o webhook dá 401 {"ok": false}
 * (CA03.14). No Spring o ";" abriria parâmetro de caminho (ou nem casaria a rota, 404), então a recusa vem antes do
 * roteamento, só para URIs de /webhook/evolution/.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class FiltroDoPontoEVirgula extends OncePerRequestFilter {

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String uri = request.getRequestURI();
		return uri == null || !uri.startsWith("/webhook/evolution/") || uri.indexOf(';') < 0;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		response.setStatus(401);
		response.setContentType("application/json");
		response.getWriter().write("{\"ok\":false}");
	}
}
