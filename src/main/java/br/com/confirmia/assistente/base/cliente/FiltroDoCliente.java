package br.com.confirmia.assistente.base.cliente;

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
 * Liga o cliente em todo pedido, antes do {@code SessaoInterceptor} e da auditoria (spec F2a, escopo 4). Na F2a toda fonte de cliente é a
 * instalação: o cliente da instalação, nunca algo que venha do pedido (D10: nenhum parâmetro, cabeçalho ou campo de corpo escolhe o cliente). A
 * F2b troca por login, instância e chave.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class FiltroDoCliente extends OncePerRequestFilter {

	private final ClienteDaInstalacao instalacao;

	FiltroDoCliente(ClienteDaInstalacao instalacao) {
		this.instalacao = instalacao;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadeia) throws ServletException, IOException {
		ContextoDoCliente.executar(instalacao.id(), () -> {
			cadeia.doFilter(request, response);
			return null;
		});
	}
}
