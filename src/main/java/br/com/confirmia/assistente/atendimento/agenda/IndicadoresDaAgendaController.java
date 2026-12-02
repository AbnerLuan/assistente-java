package br.com.confirmia.assistente.atendimento.agenda;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code GET /api/cliente/indicadores/agenda?desde=&ate=} (AG8, DG8.4): a seção Agenda dos indicadores do cliente, com os mesmos períodos e a mesma função de painel da O4
 * ({@code atendimento_indicadores}, ver). As datas são as do fuso da agenda; sem elas, os últimos 7 dias. Com a função desligada (ou sem agenda), 404: a seção não existe. É a agenda do
 * cliente inteira: o filtro por número da O4 não se aplica.
 */
@RestController
@NoPerfilAtendimento
class IndicadoresDaAgendaController {

	private static final int LIMITE_DATA = 40;

	private final AgendaNosIndicadores agenda;

	IndicadoresDaAgendaController(AgendaNosIndicadores agenda) {
		this.agenda = agenda;
	}

	@GetMapping("/api/cliente/indicadores/agenda")
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	IndicadoresDaAgendaOut indicadores(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		// O membro da equipe sem acesso aberto a um cliente não lê indicadores de cliente nenhum (o do cliente e o do acesso da ficha seguem)
		if (sessao.equipe() != null && !sessao.equipe().comAcesso()) {
			throw new ErroHttp(403, "master");
		}
		var erros = new Erros();
		String desde = Pydantic.textoDaConsulta(requisicao, erros, "desde", LIMITE_DATA);
		String ate = Pydantic.textoDaConsulta(requisicao, erros, "ate", LIMITE_DATA);
		erros.lancarSeHouver();
		var hoje = agenda.hoje().orElseThrow(() -> new ErroHttp(404, "Not Found"));
		PeriodoDosIndicadores.Periodo periodo;
		try {
			periodo = PeriodoDosIndicadores.periodo(desde, ate, hoje);
		}
		catch (PeriodoDosIndicadores.PeriodoInvalido invalido) {
			throw new ErroHttp(422, String.valueOf(invalido.getMessage()));
		}
		return agenda.secao(periodo.desde(), periodo.ate());
	}
}
