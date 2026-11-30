package br.com.confirmia.assistente.numeros;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.cliente.PainelDoCliente;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;

/**
 * {@code DELETE /api/cliente/numeros/{id}} (spec P1): o responsável do cliente desiste de um número que nunca conectou e não tem conversa. Rota livre no catálogo, com o responsável
 * conferido aqui (como {@code PUT /api/cliente/identidade}); a equipe em sessão de acesso no modo editar vale como ele e no modo ver a escrita já foi barrada
 * ({@code 403 somente_leitura}). Número de outro cliente (ou que não existe) é 404 sob o RLS. Desconectar, desligar e excluir com histórico seguem em {@code /api/numeros}, só da equipe.
 */
@RestController
@NoPerfilAtendimento
class DesistenciaDoNumeroController {

	private final DesistenciaDoNumero desistencia;
	private final NumerosDoPerfil doPerfil;
	private final PainelDoCliente painel;

	DesistenciaDoNumeroController(DesistenciaDoNumero desistencia, NumerosDoPerfil doPerfil, PainelDoCliente painel) {
		this.desistencia = desistencia;
		this.doPerfil = doPerfil;
		this.painel = painel;
	}

	@ExceptionHandler(ErroEvolution.class)
	ResponseEntity<Falha502> falhaDaEvolution(ErroEvolution erro) {
		return NumerosDoPerfil.resposta502(erro.codigo());
	}

	@DeleteMapping("/api/cliente/numeros/{id}")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Confirmacao desistir(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao,
			jakarta.servlet.http.HttpServletRequest requisicao) {
		// Cliente pendente (C2): ainda não liberado pela equipe, não mexe em número
		if (requisicao.getAttribute(br.com.confirmia.assistente.base.cliente.FiltroDoCliente.ATRIBUTO_PENDENTE) != null) {
			throw new ErroHttp(403, "cliente_pendente");
		}
		if (!painel.responsavel(sessao)) {
			throw new ErroHttp(403, "responsavel");
		}
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		desistencia.desistir(doPerfil.numeroDoPerfil(id, "desistir do número"));
		return Confirmacao.OK;
	}
}
