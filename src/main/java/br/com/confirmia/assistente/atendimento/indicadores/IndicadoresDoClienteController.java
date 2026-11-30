package br.com.confirmia.assistente.atendimento.indicadores;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.cliente.PainelDoCliente;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Os indicadores do painel do cliente (spec O, O4, CAO4.2): o mapa por dia e hora, as conversas por dia, quanto a IA resolveu sozinha, os motivos de transferência e a espera depois da
 * transferência, no período escolhido (hoje, 7, 30 dias ou datas) e só dos números do cliente da sessão (RLS). O que fica só na equipe (saúde, p90, falha, custo) continua só em
 * {@code /api/atendimento/indicadores}. O "por atendente" é só do responsável da conta ({@code 403 "responsavel"}). Com a chave do painel do cliente desligada, 404.
 */
@RestController
@NoPerfilAtendimento
class IndicadoresDoClienteController {

	private static final int LIMITE_DATA = 40;
	private static final String ROTA = "/api/cliente/indicadores";

	private final IndicadoresDoCliente indicadores;
	private final CalculoDosIndicadores calculo;
	private final NumerosDoPerfil doPerfil;
	private final PainelDoCliente painel;

	IndicadoresDoClienteController(IndicadoresDoCliente indicadores, CalculoDosIndicadores calculo, NumerosDoPerfil doPerfil, PainelDoCliente painel) {
		this.indicadores = indicadores;
		this.calculo = calculo;
		this.doPerfil = doPerfil;
		this.painel = painel;
	}

	private record Pedido(PeriodoDosIndicadores.Periodo periodo, Long numeroId) {
	}

	/** O 422 do pydantic, o período (422 com texto) e o 404 do número, nesta ordem, como a rota da equipe. */
	private Pedido ler(HttpServletRequest requisicao) {
		var erros = new Erros();
		String desde = Pydantic.textoDaConsulta(requisicao, erros, "desde", LIMITE_DATA);
		String ate = Pydantic.textoDaConsulta(requisicao, erros, "ate", LIMITE_DATA);
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		PeriodoDosIndicadores.Periodo periodo;
		try {
			periodo = PeriodoDosIndicadores.periodo(desde, ate, calculo.hoje());
		}
		catch (PeriodoDosIndicadores.PeriodoInvalido invalido) {
			throw new ErroHttp(422, String.valueOf(invalido.getMessage()));
		}
		if (numeroId != null) {
			doPerfil.numeroExistente(numeroId);
		}
		PeriodoDosIndicadores.conferirExtremos(periodo, false);
		return new Pedido(periodo, numeroId);
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	Map<String, Object> indicadores(HttpServletRequest requisicao) {
		Pedido p = ler(requisicao);
		return indicadores.indicadores(p.periodo(), p.numeroId());
	}

	@GetMapping(ROTA + ".csv")
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	ResponseEntity<byte[]> csv(HttpServletRequest requisicao) {
		Pedido p = ler(requisicao);
		String nome = "indicadores-" + p.periodo().desde() + "-a-" + p.periodo().ate() + ".csv";
		return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nome + "\"")
				.body(indicadores.csv(p.periodo(), p.numeroId()));
	}

	@GetMapping(ROTA + "/por-atendente")
	@SoNoAtendimento
	@SoComPainelDoCliente
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	Map<String, Object> porAtendente(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		if (!painel.responsavel(sessao)) {
			throw new ErroHttp(403, "responsavel");
		}
		Pedido p = ler(requisicao);
		return indicadores.porAtendente(p.periodo(), p.numeroId());
	}
}
