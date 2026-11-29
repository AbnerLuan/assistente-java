package br.com.confirmia.assistente.atendimento.nicho;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * O agente do número na ficha da equipe, bloco "IA (avançado)" (spec I3): {@code GET /api/atendimento/numeros/{numero_id}/agente} (versão do cliente, "Modelo vN disponível"
 * com a diferença, ajustes próprios x padrão e o histórico) e {@code POST /api/atendimento/numeros/{numero_id}/agente/aplicar} (corpo com a versão vista na ficha, "para"; atualiza só o que o cliente não mudou). Função
 * {@code atendimento_config}; só a equipe (a clínica recebe 403, como na aplicação do modelo); no "ver como" vale o cliente acessado. Com {@code assistente.modelo-de-nicho.ativo}
 * desligado as duas rotas respondem 404. A prévia do contexto é a rota da I1 ({@code /contexto}).
 */
@RestController
@NoPerfilAtendimento
class AgenteDoNumeroController {

	private static final String ROTA = "/api/atendimento/numeros/{numero_id}/agente";

	private final AgenteDoNumero agente;
	private final RegrasDoNicho regras;
	private final NumerosDoPerfil doPerfil;

	AgenteDoNumeroController(AgenteDoNumero agente, RegrasDoNicho regras, NumerosDoPerfil doPerfil) {
		this.agente = agente;
		this.regras = regras;
		this.doPerfil = doPerfil;
	}

	private long conferir(Long id, HttpServletRequest requisicao) {
		if (!regras.ativo()) {
			throw new ErroHttp(404, "Not Found");
		}
		if (!(requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao sessao) || sessao.equipe() == null) {
			throw new ErroHttp(403, "atendimento_config");
		}
		doPerfil.numeroExistente(id);
		return id;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	AgenteDoNumero.Estado estado(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return agente.estado(conferir(id, requisicao));
	}

	@PostMapping(ROTA + "/aplicar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "editar")
	@ComCorpoJson
	AgenteDoNumero.Aplicado aplicar(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		JsonNode corpo = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		long numero = conferir(id, requisicao);
		// "para" é a versão publicada que a ficha mostrava: se outra saiu no meio, o Aplicar recusa (409 versao_mudou)
		if (corpo == null || !corpo.isObject() || !corpo.path("para").isIntegralNumber() || !corpo.path("para").canConvertToInt()) {
			throw new ErroHttp(422, "corpo_invalido");
		}
		return agente.aplicarNovaVersao(numero, corpo.path("para").intValue());
	}
}
