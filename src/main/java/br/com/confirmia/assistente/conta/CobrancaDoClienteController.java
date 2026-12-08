package br.com.confirmia.assistente.conta;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.CobrancaDoCliente;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/**
 * A cobrança vista pelo cliente (spec A, D19): qualquer usuário do cliente recebe o que a faixa do painel precisa; só o responsável da conta (a regra única de
 * {@link Permissoes#ehResponsavel}) recebe também o plano, o valor, o link da fatura e o histórico. Cliente sem assinatura recebe {@code {"estado": null}}.
 */
@RestController
@NoPerfilAtendimento
class CobrancaDoClienteController {

	private final CobrancaDoCliente cobranca;
	private final Permissoes permissoes;

	CobrancaDoClienteController(CobrancaDoCliente cobranca, Permissoes permissoes) {
		this.cobranca = cobranca;
		this.permissoes = permissoes;
	}

	@GetMapping("/api/conta/cobranca")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> cobranca(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var equipe = sessao.equipe();
		boolean soVe = equipe != null && equipe.comAcesso() && "ver".equals(equipe.modo().valor());
		Map<String, String> funcoes = sessao.dono() ? permissoes.doMaster() : permissoes.efetivas(sessao.usuarioId());
		// Spec X, lote 2 (DXL2.6): a equipe no "Ver como" lê o que o responsável lê (a rota é só de leitura)
		boolean verComo = equipe != null && equipe.comAcesso();
		boolean responsavel = verComo || (!soVe && Permissoes.ehResponsavel(funcoes));
		return cobranca.ler(ContextoDoCliente.exigir().valor(), responsavel);
	}
}
