package br.com.confirmia.assistente.logs;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.suporte.LeituraEmCadaCliente;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Spec O, O6: os logs de UM cliente, para o filtro "por cliente" de Administração > Logs. Só o membro da equipe na instalação dele (403 {@code master} ao usuário do painel e à sessão de
 * acesso, que lê os logs do próprio cliente por {@code GET /api/logs}), só no ATENDIMENTO, e 404 se o cliente não existe. O cliente vem do caminho, nunca de parâmetro (CAF2.19). Os filtros e a
 * página são os de {@code GET /api/logs}; a lista traz só as linhas dele, nunca as do sistema nem as de outro cliente.
 */
@RestController
@NoPerfilAtendimento
class LogsDoClienteController {

	static final String ROTA = "/api/equipe/clientes/{id}/logs";

	private final LogsController logs;
	private final LeituraEmCadaCliente clientes;

	LogsDoClienteController(LogsController logs, LeituraEmCadaCliente clientes) {
		this.logs = logs;
		this.clientes = clientes;
	}

	@GetMapping(ROTA)
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	LogsController.RespostaLogs listar(@PathVariable("id") String idBruto, HttpServletRequest request, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var p = ParametrosDeLogs.de(request);
		if (clientes.ler(id, () -> Boolean.TRUE).isEmpty()) {
			throw new ErroHttp(404, "Cliente não encontrado");
		}
		return logs.pagina(p.comCliente(id), sessao, ROTA);
	}
}
