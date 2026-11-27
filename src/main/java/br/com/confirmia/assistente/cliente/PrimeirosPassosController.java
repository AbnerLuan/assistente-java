package br.com.confirmia.assistente.cliente;

import java.util.List;
import java.util.Set;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code POST /api/cliente/primeiros-passos {"acao": "revisei"|"dispensar"}} (spec P, P2, D14): "revisei" marca as instruções da IA como revisadas; "dispensar" esconde o cartão do
 * Início e é só do responsável ({@code 403 "responsavel"}). Responde 204. Com a chave do painel do cliente desligada, 404.
 */
@RestController
@NoPerfilAtendimento
class PrimeirosPassosController {

	private static final List<String> ACOES = List.of("revisei", "dispensar");
	private static final Set<String> CAMPOS = Set.of("acao");

	private final PainelDoCliente painel;

	PrimeirosPassosController(PainelDoCliente painel) {
		this.painel = painel;
	}

	@PostMapping("/api/cliente/primeiros-passos")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Void> registrar(HttpServletRequest requisicao) {
		if (!painel.modoCliente()) {
			throw new ErroHttp(404, "Not Found");
		}
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String acao = null;
		if (corpo != null) {
			var base = Pydantic.loc("body");
			var objeto = Pydantic.objeto(erros, base, corpo);
			if (objeto != null) {
				var no = objeto.get("acao");
				if (no == null) {
					Pydantic.faltando(erros, Pydantic.loc(base, "acao"));
				}
				else {
					acao = Pydantic.literal(erros, Pydantic.loc(base, "acao"), no, ACOES);
				}
				Pydantic.extraProibido(erros, base, objeto, CAMPOS);
			}
		}
		erros.lancarSeHouver();
		painel.primeirosPassos((Sessao) requisicao.getAttribute(Sessao.ATRIBUTO), java.util.Objects.requireNonNull(acao));
		return ResponseEntity.noContent().build();
	}
}
