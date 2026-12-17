package br.com.confirmia.assistente.equipe.leads;

import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.leads.LeadsDoSite;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.CorpoDoPedido;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * O formulário da página de venda (spec LD, LD2, D3 e D4): {@code POST /api/site/lead}, pública, sem sessão. Não depende de {@code assistente.conta.cadastro-aberto}; tem chave própria
 * ({@code assistente.site.leads-ligado}, padrão ligada; desligada, {@code 404}). A ordem: isca, validação ({@code 422}), limites, gravação ou atualização, aviso à equipe. Responde sempre
 * {@code 202 {"ok": true}}, inclusive para a isca, o limite estourado e o número repetido. O corpo tem no máximo 4 KB ({@code 413}). Nenhum nome, número ou IP vai para log.
 */
@RestController
@NoPerfilAtendimento
class LeadsDoSiteController {

	/** O teto do corpo desta rota (o geral das escritas é 1 MiB): o do Caddy do site é o mesmo. */
	static final int TETO_DO_CORPO = 4096;

	private final LeadsDoSite leads;
	private final boolean ligado;

	LeadsDoSiteController(LeadsDoSite leads, @Value("${assistente.site.leads-ligado:true}") boolean ligado) {
		this.leads = leads;
		this.ligado = ligado;
	}

	@PostMapping("/api/site/lead")
	@SoNoAtendimento
	@SemSessao
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> receber(HttpServletRequest requisicao) {
		if (!ligado) {
			throw new ErroHttp(404, "Not Found");
		}
		var lido = CorpoDoPedido.doAtributo(requisicao);
		if (lido != null && lido.bytes().length > TETO_DO_CORPO) {
			throw new ErroHttp(413, "Corpo grande demais");
		}
		var erros = new Erros();
		JsonNode corpoJson = Pydantic.corpoJson(requisicao, erros);
		erros.lancarSeHouver();
		if (!ModelosDosLeads.iscaPreenchida(corpoJson)) {
			var pedido = ModelosDosLeads.lerDoSite(corpoJson, erros);
			erros.lancarSeHouver();
			leads.receber(Objects.requireNonNull(pedido), requisicao.getRemoteAddr());
		}
		return ResponseEntity.status(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
	}
}
