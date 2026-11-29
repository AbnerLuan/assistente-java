package br.com.confirmia.assistente.conta;

import java.util.Map;
import java.util.Objects;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cadastral.BuscaDeCep;
import br.com.confirmia.assistente.base.equipe.cadastral.DadosCadastrais;
import br.com.confirmia.assistente.base.equipe.cadastral.RegrasDosDados;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Os dados cadastrais do cliente, vistos por ele (spec D, D1): qualquer usuário lê (só o responsável da conta recebe a ficha toda; os outros, só o nome do negócio) e só o responsável
 * salva. A sessão de acesso da equipe ("ver como") só lê. A busca de CEP serve a qualquer usuário autenticado. Nada daqui leva dado de outro cliente.
 */
@RestController
@NoPerfilAtendimento
class DadosCadastraisController {

	private static final String ROTA = "/api/conta/dados-cadastrais";

	private final DadosCadastrais dados;
	private final BuscaDeCep cep;
	private final Permissoes permissoes;
	private final ContaDoCliente conta;

	DadosCadastraisController(DadosCadastrais dados, BuscaDeCep cep, Permissoes permissoes, ContaDoCliente conta) {
		this.conta = conta;
		this.dados = dados;
		this.cep = cep;
		this.permissoes = permissoes;
	}

	private boolean responsavel(Sessao sessao) {
		Map<String, String> funcoes = sessao.dono() ? permissoes.doMaster() : permissoes.efetivas(sessao.usuarioId());
		return Permissoes.ehResponsavel(funcoes) || (sessao.usuarioId() != null && conta.responsavelDoPendente(sessao.usuarioId()));
	}

	private static boolean verComo(Sessao sessao) {
		return sessao.equipe() != null && sessao.equipe().comAcesso();
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> ler(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		boolean responsavel = responsavel(sessao);
		return dados.doCliente(ContextoDoCliente.exigir().valor(), responsavel, !responsavel || verComo(sessao));
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	@ComCorpoJson
	Map<String, Object> salvar(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var loc = Pydantic.loc("body");
		var pedido = corpo == null ? null : RegrasDosDados.lerCorpo(corpo, erros, loc);
		erros.lancarSeHouver();
		if (verComo(sessao)) {
			throw new ErroHttp(403, "somente_leitura");
		}
		if (!responsavel(sessao)) {
			throw new ErroHttp(403, "responsavel");
		}
		return dados.salvarDoCliente(ContextoDoCliente.exigir().valor(), Objects.requireNonNull(pedido), sessao.usuarioId(), loc).visao();
	}

	/** {@code estado}: {@code achado} (com logradouro, bairro, cidade, uf e codigo_ibge), {@code nao_encontrado} ou {@code indisponivel}. Sempre 200 para um CEP de 8 dígitos. */
	@GetMapping("/api/conta/cep/{cep}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> cep(@PathVariable("cep") String bruto) {
		String limpo = bruto.replaceAll("[.\\-\\s]", "");
		if (!limpo.matches("[0-9]{8}")) {
			var erros = new Erros();
			erros.adicionar(Pydantic.loc("path", "cep"), "Value error, CEP precisa ter 8 dígitos");
			throw erros.excecao();
		}
		return new java.util.LinkedHashMap<>(cep.buscar(limpo));
	}
}
