package br.com.confirmia.assistente.conta;

import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.CobrancaDoCliente;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.CheckoutDoAsaas;
import br.com.confirmia.assistente.base.erro.ErroHttp;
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
	private final ObjectProvider<CheckoutDoAsaas> checkout;

	CobrancaDoClienteController(CobrancaDoCliente cobranca, Permissoes permissoes, ObjectProvider<CheckoutDoAsaas> checkout) {
		this.cobranca = cobranca;
		this.permissoes = permissoes;
		this.checkout = checkout;
	}

	/**
	 * Spec AS (DAS.3): o responsável gera o link para cadastrar o cartão na página do Asaas durante o teste (sem cobrança no ato). {@code 404} sem o Asaas ligado; o "ver como" da equipe e quem
	 * não é o responsável recebem {@code 403}; as demais recusas (409 {@code ja_ligada}, {@code nao_e_mensal}, {@code assinatura_cancelada}; 422 {@code dados_de_cobranca}) vêm do serviço.
	 */
	@PostMapping("/api/conta/cobranca/cartao")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> cartao(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var servico = checkout.getIfAvailable();
		if (servico == null) {
			throw new ErroHttp(404, "Not Found");
		}
		if (sessao.equipe() != null && sessao.equipe().comAcesso()) {
			throw new ErroHttp(403, "somente_leitura");
		}
		Map<String, String> funcoes = sessao.dono() ? permissoes.doMaster() : permissoes.efetivas(sessao.usuarioId());
		if (!Permissoes.ehResponsavel(funcoes)) {
			throw new ErroHttp(403, "responsavel");
		}
		var link = servico.gerarParaOCliente(ContextoDoCliente.exigir().valor());
		return Map.of("link", link.link(), "expira_em", link.expiraEm().toString());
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
