package br.com.confirmia.assistente.atendimento.camadas;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;

/**
 * A prévia do contexto de um número, para a equipe (spec I1, item 5): {@code GET /api/atendimento/numeros/{numero_id}/contexto} devolve os blocos do {@code system} exatamente
 * como a IA os recebe (a mesma montagem do pedido) e as versões das camadas. Função {@code atendimento_config} (ver); no "ver como" da equipe vale o cliente acessado. A
 * clínica (sessão de usuário) não alcança: 403, como na aplicação do modelo. Só leitura: nada é gravado.
 */
@RestController
@NoPerfilAtendimento
class PreviaDoContextoController {

	private static final String ROTA = "/api/atendimento/numeros/{numero_id}/contexto";

	private final MontagemDoContexto montagem;
	private final ConfigDoAtendimento configs;
	private final NumerosDoPerfil doPerfil;

	PreviaDoContextoController(MontagemDoContexto montagem, ConfigDoAtendimento configs, NumerosDoPerfil doPerfil) {
		this.montagem = montagem;
		this.configs = configs;
		this.doPerfil = doPerfil;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_config", nivel = "ver")
	Previa previa(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		if (!(requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao sessao) || sessao.equipe() == null) {
			throw new ErroHttp(403, "atendimento_config");
		}
		doPerfil.numeroExistente(id);
		ContextoDaIa contexto = montagem.montar(configs.config(id));
		return new Previa(id, contexto.regrasFixasVersao(), contexto.segmento(), contexto.segmentoVersao(), contexto.system());
	}

	/** O corpo do 200. */
	@JsonPropertyOrder({"numero_id", "regras_fixas_versao", "segmento", "segmento_versao", "system"})
	record Previa(@JsonProperty("numero_id") long numeroId, @JsonProperty("regras_fixas_versao") int regrasFixasVersao,
			@JsonProperty("segmento") @Nullable String segmento, @JsonProperty("segmento_versao") @Nullable Integer segmentoVersao,
			@JsonProperty("system") List<Map<String, Object>> system) {
	}
}
