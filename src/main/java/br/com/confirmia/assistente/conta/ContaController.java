package br.com.confirmia.assistente.conta;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.limites.PortaoDoNumeroNovo;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/** O que o painel precisa saber da conta do cliente logado (spec C, C1, D14). */
@RestController
@NoPerfilAtendimento
class ContaController {

	private final PortaoDoNumeroNovo portao;

	ContaController(PortaoDoNumeroNovo portao) {
		this.portao = portao;
	}

	/** {@code prefixo_conexao}: com o que o identificador de uma conexão nova começa ({@code atend-c<id>-}); vazio para o cliente da instalação, que não tem regra. */
	@GetMapping("/api/conta")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> conta() {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("prefixo_conexao", portao.prefixoDoCliente());
		return saida;
	}
}
