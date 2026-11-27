package br.com.confirmia.assistente.cliente;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.NumerosDaPromessa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/** {@code GET /api/cliente/inicio?dias=7|30} (spec P, D7): os números da promessa. Com a chave desligada, 404 (antes da permissão); {@code dias} só aceita 7 e 30 (outro valor, 422). */
@RestController
@NoPerfilAtendimento
class InicioController {

	private final NumerosDaPromessa promessa;

	InicioController(NumerosDaPromessa promessa) {
		this.promessa = promessa;
	}

	@GetMapping("/api/cliente/inicio")
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	NumerosDaPromessa.Inicio inicio(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long dias = Pydantic.inteiroDaConsulta(requisicao, erros, "dias", 1, 365);
		if (dias != null && dias != 7 && dias != 30) {
			erros.adicionar(Pydantic.loc("query", "dias"), "Input should be 7 or 30");
		}
		erros.lancarSeHouver();
		return promessa.inicio(dias == null ? 7 : dias.intValue());
	}
}
