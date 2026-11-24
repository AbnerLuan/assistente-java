package br.com.confirmia.assistente.atendimento.indicadores;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As três rotas de indicadores (rotas.py:813-857). Ordem do FastAPI (D9): o 422 do pydantic, o período (422 com texto), o 404 do
 * número e só então o cálculo (onde o Python pode dar 500). Só leitura.
 */
@RestController
@NoPerfilAtendimento
class IndicadoresController {

	private static final int LIMITE_DATA = 40;
	private static final String ROTA = "/api/atendimento/indicadores";

	private final CalculoDosIndicadores calculo;
	private final SaudeESombra saudeESombra;
	private final SemRespostaAgora semResposta;
	private final CsvDosIndicadores csv;
	private final NumerosDoPerfil doPerfil;

	IndicadoresController(CalculoDosIndicadores calculo, SaudeESombra saudeESombra, SemRespostaAgora semResposta,
			CsvDosIndicadores csv, NumerosDoPerfil doPerfil) {
		this.calculo = calculo;
		this.saudeESombra = saudeESombra;
		this.semResposta = semResposta;
		this.csv = csv;
		this.doPerfil = doPerfil;
	}

	private record Pedido(String desde, String ate, Long numeroId, boolean soSaude) {
	}

	private static Pedido ler(HttpServletRequest requisicao, boolean comSoSaude) {
		var erros = new Erros();
		String desde = Pydantic.textoDaConsulta(requisicao, erros, "desde", LIMITE_DATA);
		String ate = Pydantic.textoDaConsulta(requisicao, erros, "ate", LIMITE_DATA);
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		Boolean soSaude = comSoSaude ? Pydantic.booleanoDaConsulta(requisicao, erros, "so_saude") : null;
		erros.lancarSeHouver();
		return new Pedido(desde, ate, numeroId, soSaude != null && soSaude);
	}

	private PeriodoDosIndicadores.Periodo periodo(Pedido p) {
		try {
			return PeriodoDosIndicadores.periodo(p.desde(), p.ate(), calculo.hoje());
		}
		catch (PeriodoDosIndicadores.PeriodoInvalido invalido) {
			throw new ErroHttp(422, invalido.getMessage());
		}
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	Map<String, Object> indicadores(HttpServletRequest requisicao) {
		Pedido p = ler(requisicao, true);
		var periodo = periodo(p);
		if (p.numeroId() != null) {
			doPerfil.numeroExistente(p.numeroId());
		}
		PeriodoDosIndicadores.conferirExtremos(periodo, p.soSaude());
		if (p.soSaude()) {
			return saudeESombra.soSaude(periodo, p.numeroId());
		}
		PeriodoDosIndicadores.anterior(periodo);
		return calculo.indicadores(periodo, p.numeroId());
	}

	@GetMapping(ROTA + "/sem-resposta")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	Map<String, Object> semResposta(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		Long limite = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		erros.lancarSeHouver();
		if (numeroId != null) {
			doPerfil.numeroExistente(numeroId);
		}
		return semResposta.listar(numeroId, limite == null ? 50 : limite.intValue());
	}

	@GetMapping("/api/atendimento/indicadores.csv")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_indicadores", nivel = "ver")
	ResponseEntity<byte[]> csv(HttpServletRequest requisicao) {
		Pedido p = ler(requisicao, false);
		var periodo = periodo(p);
		if (p.numeroId() != null) {
			doPerfil.numeroExistente(p.numeroId());
		}
		PeriodoDosIndicadores.conferirExtremos(periodo, false);
		byte[] corpo = csv.csv(periodo, p.numeroId());
		String nome = "indicadores-" + periodo.desde() + "-a-" + periodo.ate() + ".csv";
		return ResponseEntity.ok()
				.contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + nome + "\"")
				.body(corpo);
	}
}
