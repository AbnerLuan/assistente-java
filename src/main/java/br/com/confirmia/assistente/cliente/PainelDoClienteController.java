package br.com.confirmia.assistente.cliente;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/** {@code GET /api/cliente/painel} (spec P, D3): o modo do painel, decidido no servidor. Qualquer sessão; com a chave desligada, sempre {@code operacao}. */
@RestController
@NoPerfilAtendimento
class PainelDoClienteController {

	private final PainelDoCliente painel;

	PainelDoClienteController(PainelDoCliente painel) {
		this.painel = painel;
	}

	@GetMapping("/api/cliente/painel")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	PainelDoCliente.Painel painel(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		return painel.painel(sessao);
	}
}
