package br.com.confirmia.assistente.atendimento.nicho;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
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
 * rotas respondem 404. Ordem das recusas: 422 do caminho e do corpo, 404 da chave, 403 da clínica (só a equipe aplica), 404 do número, 422 dos campos, 404 do nicho. O "antes" de uma troca
 * ({@code sobrescrever}) vai para uma segunda linha da auditoria do cliente, com os ids e os textos substituídos, gravada na transação da troca.
 * Modelo com marcador {@code [...]} nos campos a copiar: 422 {@code modelo_incompleto: <campos>} (o formato de erro de sempre, só com {@code detail}).
 */
@RestController
@NoPerfilAtendimento
class ModeloDeNichoController {

	private static final String ROTA_DA_LISTA = "/api/atendimento/nichos";
	private static final String ROTA_DO_MODELO = "/api/atendimento/numeros/{numero_id}/modelo";

	private final RegrasDoNicho regras;
	private final ModelosPublicados modelos;
	private final AplicacaoDoModelo aplicacao;
	private final NumerosDoPerfil doPerfil;

	ModeloDeNichoController(RegrasDoNicho regras, ModelosPublicados modelos, AplicacaoDoModelo aplicacao, NumerosDoPerfil doPerfil) {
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
	List<ModelosDeNicho.ItemDaLista> listar() {
		exigirAtiva();
		return modelos.lista();
	}

	@PostMapping(ROTA_DO_MODELO)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "editar")
	@ComCorpoJson
	AplicacaoFeita aplicar(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		JsonNode corpo = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		exigirAtiva();
		// D10: aplicar o modelo é da equipe; a clínica (sessão de usuário) não alcança, mesmo com a permissão de editar a config
		if (!(requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao sessao) || sessao.equipe() == null) {
			throw new ErroHttp(403, "atendimento_config");
		}
		doPerfil.numeroExistente(id);
		if (corpo == null || !corpo.isObject() || !corpo.path("nicho").isString() || (corpo.has("sobrescrever") && !corpo.get("sobrescrever").isBoolean())) {
			throw new ErroHttp(422, "corpo_invalido");
		}
		boolean sobrescrever = corpo.path("sobrescrever").asBoolean(false);
		Sessao quem = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		var aplicado = aplicacao.aplicar(id, corpo.get("nicho").asString(), sobrescrever, quem);
		return new AplicacaoFeita(aplicado.preenchidos(), aplicado.nicho(), aplicado.versao());
	}

	/** O corpo do 200 do POST. */
	@JsonPropertyOrder({"preenchidos", "nicho", "versao"})
	record AplicacaoFeita(@JsonProperty("preenchidos") List<String> preenchidos, @JsonProperty("nicho") String nicho, @JsonProperty("versao") int versao) {
	}
}
