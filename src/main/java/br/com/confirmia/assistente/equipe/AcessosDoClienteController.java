package br.com.confirmia.assistente.equipe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.FuncoesDosClientes;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.equipe.FuncoesExtras;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * Acessos do cliente (spec O, O5): as funções extras de cada cliente, ligadas e desligadas pela equipe com motivo. Só o membro da equipe na instalação dele (o usuário do
 * painel e a sessão de acesso recebem {@code 403 "master"}), só no ATENDIMENTO: o usuário do cliente nunca liga a própria função.
 */
@RestController
@NoPerfilAtendimento
class AcessosDoClienteController {

	private static final String ROTA = "/api/equipe/clientes/{id}/acessos";
	private static final Set<String> CAMPOS = Set.of("ligada", "limite", "motivo");

	private final FuncoesDosClientes funcoes;

	AcessosDoClienteController(FuncoesDosClientes funcoes) {
		this.funcoes = funcoes;
	}

	private static long id(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return java.util.Objects.requireNonNull(id);
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> listar(@PathVariable("id") String idBruto) {
		long clienteId = id(idBruto);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("funcoes", funcoes.listar(clienteId));
		saida.put("historico", funcoes.historico(clienteId));
		return saida;
	}

	@PutMapping(ROTA + "/{funcao}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> mudar(@PathVariable("id") String idBruto, @PathVariable("funcao") String chave, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long clienteId = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		JsonNode corpo = Pydantic.corpoJson(requisicao, erros);
		var funcao = FuncoesExtras.achar(chave);
		Boolean ligada = null;
		Integer limite = null;
		String motivo = null;
		if (corpo != null) {
			JsonNode objeto = Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
			if (objeto != null) {
				Pydantic.extraProibido(erros, Pydantic.loc("body"), objeto, CAMPOS);
				if (objeto.get("motivo") == null) {
					Pydantic.faltando(erros, Pydantic.loc("body", "motivo"));
				}
				else {
					motivo = Pydantic.texto(erros, Pydantic.loc("body", "motivo"), objeto.get("motivo"), true, FuncoesDosClientes.MOTIVO_MINIMO,
							FuncoesDosClientes.MOTIVO_MAXIMO, null);
				}
				if (funcao.isPresent() && funcao.get().tipo() == FuncoesExtras.Tipo.LIMITE) {
					if (objeto.get("ligada") != null) {
						erros.adicionar(Pydantic.loc("body", "ligada"), "Extra inputs are not permitted");
					}
					if (objeto.get("limite") == null) {
						Pydantic.faltando(erros, Pydantic.loc("body", "limite"));
					}
					else {
						Long valor = Pydantic.inteiro(erros, Pydantic.loc("body", "limite"), objeto.get("limite"), 1, funcao.get().maximo());
						limite = valor == null ? null : valor.intValue();
					}
				}
				else if (funcao.isPresent()) {
					if (objeto.get("limite") != null) {
						erros.adicionar(Pydantic.loc("body", "limite"), "Extra inputs are not permitted");
					}
					if (objeto.get("ligada") == null) {
						Pydantic.faltando(erros, Pydantic.loc("body", "ligada"));
					}
					else {
						ligada = Pydantic.booleano(erros, Pydantic.loc("body", "ligada"), objeto.get("ligada"));
					}
				}
			}
		}
		erros.lancarSeHouver();
		if (funcao.isEmpty()) {
			throw new ErroHttp(404, "Função não encontrada");
		}
		var membro = sessao.equipe();
		if (membro == null || membro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		return funcoes.mudar(java.util.Objects.requireNonNull(clienteId), chave, ligada, limite, java.util.Objects.requireNonNull(motivo), membro.membroId());
	}
}
