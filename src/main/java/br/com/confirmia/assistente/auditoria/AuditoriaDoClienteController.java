package br.com.confirmia.assistente.auditoria;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.auditoria.infra.RepositorioDeAuditoria;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.suporte.LeituraEmCadaCliente;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Spec O, O6: a auditoria de UM cliente, para o filtro "por cliente" de Administração > Auditoria. A de cada cliente mora no banco dele (RLS), então a leitura entra no cliente pelo caminho
 * explícito da camada da equipe. Só o membro da equipe na instalação dele (403 {@code master} ao usuário do painel e à sessão de acesso, que já lê a do próprio cliente), só no ATENDIMENTO, e
 * 404 se o cliente não existe. O cliente vem do caminho, nunca de parâmetro (CAF2.19); os filtros são os de {@code GET /api/auditoria}.
 */
@RestController
@NoPerfilAtendimento
class AuditoriaDoClienteController {

	private final AuditoriaController auditoria;
	private final RepositorioDeAuditoria repositorio;
	private final LeituraEmCadaCliente clientes;

	AuditoriaDoClienteController(AuditoriaController auditoria, RepositorioDeAuditoria repositorio, LeituraEmCadaCliente clientes) {
		this.auditoria = auditoria;
		this.repositorio = repositorio;
		this.clientes = clientes;
	}

	@GetMapping("/api/equipe/clientes/{id}/auditoria")
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	PaginaDeAuditoria listar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var filtro = auditoria.filtros(requisicao, erros);
		return clientes.ler(id, () -> repositorio.listar(filtro.usuario(), filtro.inicio(), filtro.fim(), filtro.antesDe(), filtro.limite()))
				.orElseThrow(() -> new ErroHttp(404, "Cliente não encontrado"));
	}
}
