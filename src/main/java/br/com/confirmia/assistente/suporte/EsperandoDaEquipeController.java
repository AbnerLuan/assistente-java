package br.com.confirmia.assistente.suporte;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/**
 * {@code GET /api/equipe/esperando} (spec O, O4, CAO4.1): a fila única de conversas esperando a equipe, de todos os clientes. Só o membro da equipe na instalação dele (o usuário do painel e
 * a sessão de acesso recebem {@code 403 "master"}); só leitura, só contagens e nomes de contato.
 */
@RestController
@NoPerfilAtendimento
class EsperandoDaEquipeController {

	private final EsperandoDeTodosOsClientes esperando;

	EsperandoDaEquipeController(EsperandoDeTodosOsClientes esperando) {
		this.esperando = esperando;
	}

	@GetMapping("/api/equipe/esperando")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> esperando() {
		return esperando.fila();
	}
}
