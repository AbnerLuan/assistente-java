package br.com.confirmia.assistente.equipe;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cadastral.BuscaDeCep;
import br.com.confirmia.assistente.base.equipe.cadastral.DadosCadastrais;
import br.com.confirmia.assistente.base.equipe.cadastral.RegrasDosDados;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.DadosNoAsaas;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Os dados cadastrais de um cliente, vistos e editados pela equipe (spec D, D1): a ficha vigente com o histórico, a gravação (sem a trava da D6) e a repetição da atualização no
 * Asaas. Só o membro da equipe na instalação dele (usuário do painel e sessão de acesso recebem {@code 403 "master"}); só no ATENDIMENTO. A rota do Asaas responde {@code 404} com a
 * chave desligada.
 */
@RestController
@NoPerfilAtendimento
class DadosCadastraisDaEquipeController {

	private static final String ROTA = "/api/equipe/clientes/{id}/dados-cadastrais";

	private final DadosCadastrais dados;
	private final BuscaDeCep cep;
	private final ObjectProvider<DadosNoAsaas> asaas;

	DadosCadastraisDaEquipeController(DadosCadastrais dados, BuscaDeCep cep, ObjectProvider<DadosNoAsaas> asaas) {
		this.dados = dados;
		this.cep = cep;
		this.asaas = asaas;
	}

	private static SessaoDaEquipe membro(Sessao sessao) {
		SessaoDaEquipe membro = sessao.equipe();
		if (membro == null || membro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		return membro;
	}

	private static long id(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return Objects.requireNonNull(id);
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> ler(@PathVariable("id") String idBruto) {
		return dados.daEquipe(id(idBruto));
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> salvar(@PathVariable("id") String idBruto, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		long clienteId = id(idBruto);
		var membro = membro(sessao);
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var loc = Pydantic.loc("body");
		var pedido = corpo == null ? null : RegrasDosDados.lerCorpo(corpo, erros, loc);
		erros.lancarSeHouver();
		return dados.salvarDaEquipe(clienteId, Objects.requireNonNull(pedido), membro.membroId(), loc).visao();
	}

	/** Repete a atualização do cliente no Asaas (a que falhou depois de uma versão nova). {@code 409 nao_ligado} se o cliente não está no Asaas; {@code 502} se falhar de novo. */
	@PostMapping(ROTA + "/asaas")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> repetirNoAsaas(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		long clienteId = id(idBruto);
		membro(sessao);
		DadosNoAsaas servico = asaas.getIfAvailable();
		if (servico == null) {
			throw new ErroHttp(404, "Not Found");
		}
		servico.repetir(clienteId);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("atualizado", true);
		return saida;
	}

	/** A mesma busca de CEP da conta do cliente, para o formulário da equipe. */
	@GetMapping("/api/equipe/cep/{cep}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> cep(@PathVariable("cep") String bruto) {
		String limpo = bruto.replaceAll("[.\\-\\s]", "");
		if (!limpo.matches("[0-9]{8}")) {
			var erros = new Erros();
			erros.adicionar(Pydantic.loc("path", "cep"), "Value error, CEP precisa ter 8 dígitos");
			throw erros.excecao();
		}
		return new LinkedHashMap<>(cep.buscar(limpo));
	}
}
