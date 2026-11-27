package br.com.confirmia.assistente.atendimento.nicho;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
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
 * O modelo do nicho, para a equipe (VE, D10): {@code GET /api/atendimento/nichos} (a lista) e {@code POST /api/atendimento/numeros/{numero_id}/modelo}
 * (função {@code atendimento_config}; no "ver como" da equipe vale o cliente acessado). Com {@code assistente.modelo-de-nicho.ativo} desligado as duas
 * rotas respondem 404. Ordem das recusas: 422 do caminho e do corpo, 404 da chave e do número, 422 dos campos, 404 do nicho. O "antes" de uma troca
 * ({@code sobrescrever}) vai para uma segunda linha da auditoria do cliente, com os ids e os textos substituídos, gravada na transação da troca.
 * Modelo com marcador {@code [A ...]} nos campos a copiar: 422 modelo_incompleto com a lista dos campos.
 */
@RestController
@NoPerfilAtendimento
class ModeloDeNichoController {

	private static final String ROTA_DA_LISTA = "/api/atendimento/nichos";
	private static final String ROTA_DO_MODELO = "/api/atendimento/numeros/{numero_id}/modelo";

	private final RegrasDoNicho regras;
	private final ModelosDeNicho modelos;
	private final AplicacaoDoModelo aplicacao;
	private final NumerosDoPerfil doPerfil;

	ModeloDeNichoController(RegrasDoNicho regras, ModelosDeNicho modelos, AplicacaoDoModelo aplicacao, NumerosDoPerfil doPerfil) {
		this.regras = regras;
		this.modelos = modelos;
		this.aplicacao = aplicacao;
		this.doPerfil = doPerfil;
	}

	private void exigirAtiva() {
		if (!regras.ativo()) {
			throw new ErroHttp(404, "Not Found");
		}
	}

	@GetMapping(ROTA_DA_LISTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	List<Map<String, Object>> listar() {
		exigirAtiva();
		return modelos.lista();
	}

	@PostMapping(ROTA_DO_MODELO)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> aplicar(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		JsonNode corpo = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		exigirAtiva();
		doPerfil.numeroExistente(id);
		if (corpo == null || !corpo.isObject() || !corpo.path("nicho").isString() || (corpo.has("sobrescrever") && !corpo.get("sobrescrever").isBoolean())) {
			throw new ErroHttp(422, "corpo_invalido");
		}
		boolean sobrescrever = corpo.path("sobrescrever").asBoolean(false);
		Sessao quem = requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao dessa ? dessa : null;
		var aplicado = aplicacao.aplicar(id, corpo.get("nicho").asString(), sobrescrever, quem);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("preenchidos", aplicado.preenchidos());
		saida.put("nicho", aplicado.nicho());
		saida.put("versao", aplicado.versao());
		return saida;
	}

	/** 422 {@code {"detail":"modelo_incompleto","campos":[...]}}: o modelo ainda tem texto a escrever nos campos que seriam copiados. */
	@ExceptionHandler(AplicacaoDoModelo.ModeloIncompleto.class)
	ResponseEntity<Map<String, Object>> incompleto(AplicacaoDoModelo.ModeloIncompleto erro) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("detail", erro.getMessage());
		corpo.put("campos", erro.campos());
		return ResponseEntity.status(422).contentType(MediaType.APPLICATION_JSON).body(corpo);
	}
}
