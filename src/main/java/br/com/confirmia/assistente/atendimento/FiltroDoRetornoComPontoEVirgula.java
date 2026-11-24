package br.com.confirmia.assistente.atendimento;

import java.io.IOException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * No Starlette o ";" no caminho é texto comum do segmento: {@code /gateway/retorno;x=1} não é a rota do callback e dá o 404 de sempre
 * (D13). O Tomcat tira o parâmetro de caminho e o Spring casaria a rota, então a recusa vem antes do roteamento, só para esse prefixo.
 */
@Component
@NoPerfilAtendimento
@Order(Ordered.HIGHEST_PRECEDENCE)
class FiltroDoRetornoComPontoEVirgula extends OncePerRequestFilter {

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String uri = request.getRequestURI();
		return uri == null || !uri.startsWith("/gateway/retorno") || uri.indexOf(';') < 0;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		response.setStatus(404);
		response.setContentType("application/json");
		response.getWriter().write("{\"detail\":\"Not Found\"}");
	}
}
