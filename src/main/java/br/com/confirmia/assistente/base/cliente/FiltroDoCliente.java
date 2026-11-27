package br.com.confirmia.assistente.base.cliente;

import java.io.IOException;
import java.util.Optional;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import br.com.confirmia.assistente.base.equipe.AcessoDaEquipe;
import br.com.confirmia.assistente.base.equipe.AcessosDaEquipe;
import br.com.confirmia.assistente.base.equipe.MembroDaEquipe;
import br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe;
import br.com.confirmia.assistente.base.seguranca.ServicoDeToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Liga o cliente em todo pedido que traz uma sessão, antes do {@code SessaoInterceptor} e da auditoria (spec F2b, D10). O cliente vem do
 * {@code Authorization} já conferido (assinatura e tempo): usuário do painel, pela função {@code cliente_do_usuario} da V6 (sem tocar em tabela de
 * negócio); membro da equipe (token {@code e:<id>}, ou o {@code admin} de antes da F4, que vale como o membro {@code dono}, spec F4, D7), pela camada da equipe:
 * ativo e com a versão do token, liga a sessão dele sobre o cliente da instalação; com a claim {@code acs} (acesso a um cliente, F4b, D9), o acesso tem de estar vigente
 * (do membro, não encerrado, não vencido) e o cliente é o dele, em qualquer situação. Usuário de cliente {@code encerrado} não tem sessão (D14). Nunca de parâmetro, cabeçalho ou campo de corpo: nada do pedido além do token assinado escolhe o
 * cliente.
 * <p>
 * Sem token, com token inválido ou de usuário que não existe mais: nenhum cliente. O 401 de hoje sai do {@code SessaoInterceptor} sem tocar em
 * tabela de negócio (sem cliente, a leitura falharia fechada). As rotas sem sessão ({@code @SemSessao}: login, passe, webhook, retorno do gateway)
 * resolvem o próprio cliente por fonte confiável ({@link ContextoDoCliente#naRota}); o que o filtro ligou do token, se houver, é trocado por ele.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class FiltroDoCliente extends OncePerRequestFilter {

	/** Atributo do pedido: a sessão é de um cliente {@code pendente} (D15); só as rotas livres respondem. */
	public static final String ATRIBUTO_PENDENTE = "assistente.cliente-pendente";

	private final ClienteDaInstalacao instalacao;
	private final ServicoDeToken token;
	private final ResolvedorDoCliente resolvedor;
	private final RepositorioDaEquipe equipe;
	private final AcessosDaEquipe acessos;

	FiltroDoCliente(ClienteDaInstalacao instalacao, ServicoDeToken token, ResolvedorDoCliente resolvedor, RepositorioDaEquipe equipe, AcessosDaEquipe acessos) {
		this.acessos = acessos;
		this.instalacao = instalacao;
		this.token = token;
		this.resolvedor = resolvedor;
		this.equipe = equipe;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain cadeia) throws ServletException, IOException {
		Optional<ServicoDeToken.Identidade> quem = token.identificar(request.getHeader("Authorization"));
		if (quem.isEmpty()) {
			cadeia.doFilter(request, response);
			return;
		}
		ServicoDeToken.Identidade identidade = quem.get();
		Long usuario = identidade.usuarioId();
		if (usuario != null) {
			Optional<ResolvedorDoCliente.ClienteResolvido> cliente = resolvedor.doUsuario(usuario);
			if (cliente.isEmpty() || cliente.get().encerrado()) {
				// Cliente que não existe ou encerrado: nenhum contexto, e o 401 sai do SessaoInterceptor sem tocar em tabela de negócio (o suspenso continua)
				cadeia.doFilter(request, response);
				return;
			}
			if (cliente.get().pendente()) {
				// Cliente pendente (spec C, D15): o contexto liga (as rotas livres leem o que é dele), e o SessaoInterceptor recusa o resto
				request.setAttribute(ATRIBUTO_PENDENTE, true);
			}
			ContextoDoCliente.doPedido(cliente.get().id(), () -> {
				cadeia.doFilter(request, response);
				return null;
			});
			return;
		}
		Optional<SessaoDaEquipe> sessao = sessaoDaEquipe(identidade);
		if (sessao.isEmpty()) {
			// Membro que não existe, inativo ou de outra versão: nenhum contexto, e o 401 sai do SessaoInterceptor sem tocar em tabela de negócio
			cadeia.doFilter(request, response);
			return;
		}
		SessaoDaEquipe membro = sessao.get();
		IdDoCliente doPedido = instalacao.id();
		if (identidade.acessoId() != null) {
			Optional<AcessoDaEquipe> acesso = acessos.vigente(identidade.acessoId(), membro.membroId());
			if (acesso.isEmpty()) {
				// Acesso encerrado, vencido, de outro membro ou que não existe: nenhum contexto, e o 401 sai do SessaoInterceptor
				cadeia.doFilter(request, response);
				return;
			}
			membro = new SessaoDaEquipe(membro.membroId(), membro.login(), membro.papel(), acesso.get().id(), acesso.get().modo());
			doPedido = new IdDoCliente(acesso.get().clienteId());
		}
		ContextoDoCliente.daEquipe(membro, doPedido, () -> {
			cadeia.doFilter(request, response);
			return null;
		});
	}

	/** O membro do token na camada da equipe: o do id (com a versão), ou o dono para o {@code admin} de antes da F4. */
	private Optional<SessaoDaEquipe> sessaoDaEquipe(ServicoDeToken.Identidade identidade) {
		Long id = identidade.membroId();
		Long versao = identidade.versao();
		Optional<MembroDaEquipe> membro = id == null ? equipe.dono() : equipe.porId(id);
		return membro.filter(MembroDaEquipe::ativo)
				.filter(m -> versao == null || versao == m.versaoSessao())
				.map(m -> SessaoDaEquipe.propria(m.id(), m.login(), m.papel()));
	}
}
