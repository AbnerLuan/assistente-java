package br.com.confirmia.assistente.suporte;

import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As rotas do suporte da equipe (spec Suporte, S1 e S2, D14): só a sessão da equipe na instalação dela (o usuário do painel e a sessão de acesso recebem {@code 403 "master"}),
 * só no ATENDIMENTO e só com a chave ligada (desligada, o controller não existe e a rota dá 404). Tudo vem da camada da equipe: nenhuma rota entra no contexto de um cliente.
 */
@RestController
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
class SuporteController {

	private static final List<String> SITUACOES = List.of("pendente", "ativo", "suspenso", "encerrado");

	private final ListaDeClientes lista;

	SuporteController(ListaDeClientes lista) {
		this.lista = lista;
	}

	@GetMapping("/api/equipe/suporte/clientes")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> clientes(HttpServletRequest requisicao) {
		var erros = new Erros();
		String situacao = Pydantic.literalDaConsulta(requisicao, erros, "situacao", SITUACOES);
		erros.lancarSeHouver();
		return lista.listar(situacao);
	}
}
