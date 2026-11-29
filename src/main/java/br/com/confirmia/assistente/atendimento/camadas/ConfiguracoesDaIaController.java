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
 * As rotas de Configurações › IA da equipe (spec I2): {@code /api/equipe/ia/...}. Só a sessão da equipe sem acesso a cliente ({@code 403 "master"} aos demais); quem não é
 * administrador (papel {@code dono} ou com a permissão "pode publicar a IA") lê e recebe {@code 403 "administrador"} ao gravar, descartar ou publicar. A prévia só calcula: não grava nada.
 */
@RestController
@NoPerfilAtendimento
class ConfiguracoesDaIaController {

	private static final String REGRAS = "/api/equipe/ia/regras-fixas";
	private static final String SEGMENTOS = "/api/equipe/ia/segmentos";
	private static final String SEGMENTO = SEGMENTOS + "/{segmento}";
	private static final String AJUSTES = "/api/equipe/ia/ajustes-padrao";

	private final ConfiguracoesDaIa configuracoes;

	ConfiguracoesDaIaController(ConfiguracoesDaIa configuracoes) {
		this.configuracoes = configuracoes;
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

	// --- regras fixas ---

	@GetMapping(REGRAS)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> regras(HttpServletRequest requisicao) {
		return configuracoes.regrasFixas(membro(requisicao));
	}

	@PutMapping(REGRAS + "/rascunho")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> salvarRascunhoDasRegras(HttpServletRequest requisicao) {
		var quem = membro(requisicao);
		configuracoes.exigirAdministrador(quem);
		return configuracoes.salvarRascunhoDasRegras(quem, corpo(requisicao));
	}

	@DeleteMapping(REGRAS + "/rascunho")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void descartarRascunhoDasRegras(HttpServletRequest requisicao) {
		configuracoes.descartarRascunhoDasRegras(membro(requisicao));
	}

	@PostMapping(REGRAS + "/previa")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> previaDasRegras(HttpServletRequest requisicao) {
		membro(requisicao);
		return configuracoes.previaDasRegras(corpo(requisicao));
	}

	@PostMapping(REGRAS + "/publicar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> publicarRegras(HttpServletRequest requisicao) {
		var quem = membro(requisicao);
		configuracoes.exigirAdministrador(quem);
		return configuracoes.publicarRegras(quem, corpo(requisicao));
	}

	@GetMapping(REGRAS + "/versoes")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> versoesDasRegras() {
		return configuracoes.historicoDasRegras();
	}

	@GetMapping(REGRAS + "/versoes/{versao}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> versaoDasRegras(@PathVariable("versao") String versao) {
		return configuracoes.versaoDasRegras(versao(versao));
	}

	@PostMapping(REGRAS + "/versoes/{versao}/voltar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> voltarRegras(@PathVariable("versao") String versao, HttpServletRequest requisicao) {
		var quem = membro(requisicao);
		configuracoes.exigirAdministrador(quem);
		return configuracoes.voltarRegras(quem, versao(versao), corpo(requisicao));
	}

	// --- modelos de segmento ---

	@GetMapping(SEGMENTOS)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> segmentos() {
		return configuracoes.segmentos();
	}

	@GetMapping(SEGMENTO)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> segmento(@PathVariable("segmento") String segmento, HttpServletRequest requisicao) {
		return configuracoes.segmento(membro(requisicao), segmento);
	}

	@PutMapping(SEGMENTO + "/rascunho")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> salvarRascunhoDoSegmento(@PathVariable("segmento") String segmento, HttpServletRequest requisicao) {
		var quem = membro(requisicao);
		configuracoes.exigirAdministrador(quem);
		return configuracoes.salvarRascunhoDoSegmento(quem, segmento, corpo(requisicao));
	}

	@DeleteMapping(SEGMENTO + "/rascunho")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void descartarRascunhoDoSegmento(@PathVariable("segmento") String segmento, HttpServletRequest requisicao) {
		configuracoes.descartarRascunhoDoSegmento(membro(requisicao), segmento);
	}

	@PostMapping(SEGMENTO + "/previa")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> previaDoSegmento(@PathVariable("segmento") String segmento, HttpServletRequest requisicao) {
		membro(requisicao);
		return configuracoes.previaDoSegmento(segmento, corpo(requisicao));
	}

	@PostMapping(SEGMENTO + "/publicar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> publicarSegmento(@PathVariable("segmento") String segmento, HttpServletRequest requisicao) {
		var quem = membro(requisicao);
		configuracoes.exigirAdministrador(quem);
		return configuracoes.publicarSegmento(quem, segmento, corpo(requisicao));
	}

	@GetMapping(SEGMENTO + "/versoes")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> versoesDoSegmento(@PathVariable("segmento") String segmento) {
		return configuracoes.historicoDoSegmento(segmento);
	}

	@GetMapping(SEGMENTO + "/versoes/{versao}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> versaoDoSegmento(@PathVariable("segmento") String segmento, @PathVariable("versao") String versao) {
		return configuracoes.versaoDoSegmento(segmento, versao(versao));
	}

	@PostMapping(SEGMENTO + "/versoes/{versao}/voltar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> voltarSegmento(@PathVariable("segmento") String segmento, @PathVariable("versao") String versao, HttpServletRequest requisicao) {
		var quem = membro(requisicao);
		configuracoes.exigirAdministrador(quem);
		return configuracoes.voltarSegmento(quem, segmento, versao(versao), corpo(requisicao));
	}

	// --- ajustes padrão ---

	@GetMapping(AJUSTES)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> ajustes(HttpServletRequest requisicao) {
		return configuracoes.ajustesPadrao(membro(requisicao));
	}

	@PutMapping(AJUSTES)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> publicarAjustes(HttpServletRequest requisicao) {
		var quem = membro(requisicao);
		configuracoes.exigirAdministrador(quem);
		return configuracoes.publicarAjustesPadrao(quem, corpo(requisicao));
	}
}
