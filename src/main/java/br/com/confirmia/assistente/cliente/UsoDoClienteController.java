package br.com.confirmia.assistente.cliente;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/**
 * {@code GET /api/cliente/uso} (spec P, P3, D9): as respostas da IA no mês, a franquia e a situação, sem valor em dólar. De qualquer usuário do cliente (a função {@code conta} da C1
 * ainda não existe: o uso é só uma contagem do próprio cliente). Chave desligada ou instalação: 404 antes da permissão.
 */
@RestController
@NoPerfilAtendimento
class UsoDoClienteController {

	private final UsoDoCliente uso;
	private final PainelDoCliente painel;

	UsoDoClienteController(UsoDoCliente uso, PainelDoCliente painel) {
		this.uso = uso;
		this.painel = painel;
	}

	@GetMapping("/api/cliente/uso")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	UsoDoCliente.Uso uso() {
		if (!painel.modoCliente()) {
			throw new ErroHttp(404, "Not Found");
		}
		return uso.doMes();
	}
}
