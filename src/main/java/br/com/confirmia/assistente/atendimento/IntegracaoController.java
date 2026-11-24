package br.com.confirmia.assistente.atendimento;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/**
 * A integração técnica do painel (rotas.py:910-1031). Só existe no ATENDIMENTO; no PESSOAL as duas rotas dão o 404 {@code Not Found} antes
 * do token e da permissão (a rota nem é mapeada: o 404 é o do roteador, como no OpenAPI do Python).
 */
@RestController
@NoPerfilAtendimento
class IntegracaoController {

	private final IntegracaoDoPainel painel;

	IntegracaoController(IntegracaoDoPainel painel) {
		this.painel = painel;
	}

	@GetMapping("/api/atendimento/integracao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_integracao", nivel = "ver")
	Map<String, Object> integracao() {
		return painel.situacao();
	}

	@PostMapping("/api/atendimento/integracao/testar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_integracao", nivel = "editar")
	Map<String, Object> testar() {
		return painel.testar();
	}
}
