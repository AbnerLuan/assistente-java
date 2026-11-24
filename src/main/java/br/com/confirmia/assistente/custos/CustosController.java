package br.com.confirmia.assistente.custos;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.erro.Pydantic;
import jakarta.servlet.http.HttpServletRequest;

/** GET /api/custos (rotas.py:1861): totais em US$ e o período dos últimos {@code dias} (hoje incluído). */
@RestController
class CustosController {

	private final RelatorioDeCustos relatorio;

	CustosController(RelatorioDeCustos relatorio) {
		this.relatorio = relatorio;
	}

	@GetMapping("/api/custos")
	@ExigePermissao(funcao = "custos", nivel = "ver")
	Map<String, Object> custos(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long dias = Pydantic.inteiroDaConsulta(requisicao, erros, "dias", 1, 366);
		erros.lancarSeHouver();
		return relatorio.resumoGeral(dias == null ? 30 : dias.intValue());
	}
}
