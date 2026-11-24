package br.com.confirmia.assistente.logs;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.auditoria.Auditoria;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SemSessao;
import br.com.confirmia.assistente.logs.infra.ConsultaDeLogs;
import jakarta.servlet.http.HttpServletRequest;

/** Leitura dos logs do servidor (spec 30 do Python): GET /api/logs e GET /api/logs/origens. */
@RestController
class LogsController {

	private static final Logger log = LoggerFactory.getLogger(LogsController.class);
	private static final Duration JANELA_AUDITORIA_AUTO = Duration.ofMinutes(15);
	private static final String ROTA = "/api/logs";

	private final ConsultaDeLogs consulta;
	private final Auditoria auditoria;

	LogsController(ConsultaDeLogs consulta, Auditoria auditoria) {
		this.consulta = consulta;
		this.auditoria = auditoria;
	}

	record RespostaLogs(List<ItemDeLog> itens, Long proximo) {
	}

	@GetMapping(ROTA)
	@ExigePermissao(funcao = "logs", nivel = "ver")
	RespostaLogs listar(HttpServletRequest request, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var p = ParametrosDeLogs.de(request);
		String inicio = Instantes.converter(p.desde(), "desde", false, consulta.zona());
		String fim = Instantes.converter(p.ate(), "ate", true, consulta.zona());
		boolean ateSoComData = p.ate() != null && !p.ate().isEmpty() && p.ate().strip().length() <= 10;
		var pagina = consulta.listar(p, inicio, fim, ateSoComData);
		auditar(sessao, p);
		var itens = pagina.itens();
		return new RespostaLogs(itens, pagina.mais() ? itens.getLast().id() : null);
	}

	@GetMapping(ROTA + "/origens")
	@ExigePermissao(funcao = "logs", nivel = "ver")
	Map<String, List<String>> origens() {
		return Map.of("itens", consulta.origens());
	}

	/** redirect_slashes do FastAPI: 307 para a rota sem barra, com a query, antes de qualquer autenticação. */
	@GetMapping({ROTA + "/", ROTA + "/origens/"})
	@SemSessao
	@br.com.confirmia.assistente.base.seguranca.RedirectDeBarra
	ResponseEntity<Void> semBarra(HttpServletRequest request) {
		var destino = new StringBuilder(request.getRequestURL());
		destino.setLength(destino.length() - 1);
		if (request.getQueryString() != null) {
			destino.append('?').append(request.getQueryString());
		}
		return ResponseEntity.status(HttpStatus.TEMPORARY_REDIRECT).header(HttpHeaders.LOCATION, destino.toString()).build();
	}

	/**
	 * A leitura fica na auditoria só com o nome dos filtros (nunca o texto da busca, a origem nem o resultado).
	 * `auto=1` vem do cliente e só dispensa o registro se o mesmo usuário já tem uma leitura de logs nos últimos 15 min.
	 */
	private void auditar(Sessao sessao, ParametrosDeLogs p) {
		try {
			auditoria.registrarLeitura(sessao, "GET", ROTA, alvo(p), 200, p.auto(), JANELA_AUDITORIA_AUTO);
		}
		catch (Exception erro) {
			log.error("Falha ao gravar a auditoria da leitura dos logs", erro);
		}
	}

	/** O json.dumps do Python: {"nivel": "ERROR", "filtros": "busca, origem, periodo", "auto": 1}. */
	static String alvo(ParametrosDeLogs p) {
		var usados = new java.util.ArrayList<String>();
		if (preenchido(p.busca())) {
			usados.add("busca");
		}
		if (preenchido(p.origem())) {
			usados.add("origem");
		}
		if (preenchido(p.desde()) || preenchido(p.ate())) {
			usados.add("periodo");
		}
		var json = new StringBuilder("{\"nivel\": \"").append(p.nivel()).append('"');
		if (!usados.isEmpty()) {
			json.append(", \"filtros\": \"").append(String.join(", ", usados)).append('"');
		}
		if (p.auto()) {
			json.append(", \"auto\": 1");
		}
		return json.append('}').toString();
	}

	private static boolean preenchido(String valor) {
		return valor != null && !valor.isEmpty();
	}
}
