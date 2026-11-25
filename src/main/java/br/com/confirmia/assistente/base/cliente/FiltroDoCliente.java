package br.com.confirmia.assistente.base.cliente;

import java.io.IOException;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Liga o cliente em todo pedido que traz uma sessão, antes do {@code SessaoInterceptor} e da auditoria (spec F2b, D10). O cliente vem do
 * {@code Authorization} já conferido (assinatura e tempo, sem tocar no banco): usuário do painel, pela função {@code cliente_do_usuario} da V6;
 * sessão {@code master}, o cliente da instalação. Nunca de parâmetro, cabeçalho ou campo de corpo: nada do pedido além do token assinado escolhe o
 * cliente.
 * <p>
 * Sem token, com token inválido ou de usuário que não existe mais: nenhum cliente. O 401 de hoje sai do {@code SessaoInterceptor} sem tocar em
 * tabela de negócio (sem cliente, a leitura falharia fechada). As rotas sem sessão ({@code @SemSessao}: login, passe, webhook, retorno do gateway)
 * resolvem o próprio cliente por fonte confiável ({@link ContextoDoCliente#naRota}); o que o filtro ligou do token, se houver, é trocado por ele.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class FiltroDoCliente extends OncePerRequestFilter {

	private final ClienteDaInstalacao instalacao;
	private final ServicoDeToken token;
	private final ResolvedorDoCliente resolvedor;

	FiltroDoCliente(ClienteDaInstalacao instalacao, ServicoDeToken token, ResolvedorDoCliente resolvedor) {
		this.instalacao = instalacao;
		this.token = token;
		this.resolvedor = resolvedor;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadeia) throws ServletException, IOException {
		Optional<IdDoCliente> cliente = clienteDoToken(request.getHeader("Authorization"));
		if (cliente.isEmpty()) {
			cadeia.doFilter(request, response);
			return;
		}
		ContextoDoCliente.doPedido(cliente.get(), () -> {
			cadeia.doFilter(request, response);
			return null;
		});
	}

	private Optional<IdDoCliente> clienteDoToken(@Nullable String authorization) {
		Optional<ServicoDeToken.Identidade> quem = token.identificar(authorization);
		if (quem.isEmpty()) {
			return Optional.empty();
		}
		Long usuario = quem.get().usuarioId();
		return usuario == null ? Optional.of(instalacao.id()) : resolvedor.doUsuario(usuario);
	}
}
