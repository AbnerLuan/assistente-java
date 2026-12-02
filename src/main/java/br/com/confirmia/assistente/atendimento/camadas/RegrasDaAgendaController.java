package br.com.confirmia.assistente.atendimento.camadas;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * As rotas da aba "Regras da agenda" de Configurações › IA (AG4, DG4.9): {@code /api/equipe/ia/regras-da-agenda...}, no molde das regras fixas. Só a sessão da equipe sem acesso a
 * cliente; gravar, descartar e publicar só o administrador ({@code 403 "administrador"}).
 */
@RestController
@NoPerfilAtendimento
class RegrasDaAgendaController {

	private static final String BASE = "/api/equipe/ia/regras-da-agenda";

	private final RegrasDaAgendaDaEquipe regras;

	RegrasDaAgendaController(RegrasDaAgendaDaEquipe regras) {
		this.regras = regras;
	}

	private static SessaoDaEquipe membro(HttpServletRequest requisicao) {
		if (requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao sessao && sessao.equipe() != null) {
			return sessao.equipe();
		}
		throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
	}

	private static JsonNode corpo(HttpServletRequest requisicao) {
		var erros = new Erros();
		JsonNode lido = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		JsonNode objeto = Pydantic.objeto(erros, Pydantic.loc("body"), lido);
		erros.lancarSeHouver();
		return objeto;
	}

	private static int versao(String bruto) {
		var erros = new Erros();
		Long v = Pydantic.inteiroDoCaminho(erros, "versao", bruto, 1, Integer.MAX_VALUE);
		erros.lancarSeHouver();
		return v.intValue();
	}

	@GetMapping(BASE)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> ler(HttpServletRequest requisicao) {
		return regras.regras(membro(requisicao));
	}

	@PutMapping(BASE + "/rascunho")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> salvarRascunho(HttpServletRequest requisicao) {
		return regras.salvarRascunho(membro(requisicao), corpo(requisicao));
	}

	@DeleteMapping(BASE + "/rascunho")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void descartarRascunho(HttpServletRequest requisicao) {
		regras.descartarRascunho(membro(requisicao));
	}

	@PostMapping(BASE + "/previa")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> previa(HttpServletRequest requisicao) {
		membro(requisicao);
		return regras.previa(corpo(requisicao));
	}

	@PostMapping(BASE + "/publicar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> publicar(HttpServletRequest requisicao) {
		return regras.publicar(membro(requisicao), corpo(requisicao));
	}

	@GetMapping(BASE + "/versoes")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> versoes() {
		return regras.historico();
	}

	@GetMapping(BASE + "/versoes/{versao}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> umaVersao(@PathVariable("versao") String versao) {
		return regras.umaVersao(versao(versao));
	}

	@PostMapping(BASE + "/versoes/{versao}/voltar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> voltar(@PathVariable("versao") String versao, HttpServletRequest requisicao) {
		return regras.voltar(membro(requisicao), versao(versao), corpo(requisicao));
	}
}
