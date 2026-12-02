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
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code GET /api/cliente/agenda/uso-da-ia?desde=&ate=} (AG8, DG8.7): o uso da IA na agenda, só na sessão de acesso da equipe a um cliente (a aba Técnico da ficha). O custo em dólar não
 * aparece ao cliente (como na O4): para a sessão do cliente, 403. Com a função desligada, 404 (como as outras rotas da agenda).
 */
@RestController
@NoPerfilAtendimento
class UsoDaIaNaAgendaController {

	private static final int LIMITE_DATA = 40;

	private final UsoDaIaNaAgenda uso;
	private final AgendaNosIndicadores agenda;

	UsoDaIaNaAgendaController(UsoDaIaNaAgenda uso, AgendaNosIndicadores agenda) {
		this.uso = uso;
		this.agenda = agenda;
	}

	@GetMapping("/api/cliente/agenda/uso-da-ia")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	UsoDaIaNaAgendaOut usoDaIa(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		if (sessao.equipe() == null || !sessao.equipe().comAcesso()) {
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
		return uso.calcular(periodo.desde(), periodo.ate());
	}
}
