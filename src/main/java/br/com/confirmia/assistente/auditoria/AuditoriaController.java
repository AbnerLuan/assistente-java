package br.com.confirmia.assistente.auditoria;

import java.time.LocalDate;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.auditoria.infra.RepositorioDeAuditoria;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.tempo.IsoDoPython;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.erro.Pydantic;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O leitor da auditoria (rotas.py:865-901): só o dono, as mais novas primeiro, com filtros por usuário e por dia (hora
 * local) e paginação por {@code antes_de}. Ler a auditoria não grava linha (só escrita é auditada).
 */
@RestController
class AuditoriaController {

	private static final String PADRAO_USUARIO = "^(master|[1-9][0-9]{0,17})$";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final RepositorioDeAuditoria repositorio;

	AuditoriaController(RepositorioDeAuditoria repositorio) {
		this.repositorio = repositorio;
	}

	@GetMapping("/api/auditoria")
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	PaginaDeAuditoria listar(HttpServletRequest requisicao) {
		var filtro = filtros(requisicao, null);
		return repositorio.listar(filtro.usuario(), filtro.inicio(), filtro.fim(), filtro.antesDe(), filtro.limite());
	}

	record Filtros(String usuario, LocalDate inicio, LocalDate fim, Long antesDe, long limite) {
	}

	/** Os filtros de query desta rota e da rota da equipe ({@link AuditoriaDoClienteController}); {@code acumulados} vem de quem já leu o {id} do caminho. */
	Filtros filtros(HttpServletRequest requisicao, @Nullable Erros acumulados) {
		var erros = acumulados == null ? new Erros() : acumulados;
		String usuario = texto(requisicao, "usuario", erros, null, PADRAO_USUARIO);
		String desde = texto(requisicao, "desde", erros, 10, null);
		String ate = texto(requisicao, "ate", erros, 10, null);
		Long antesDe = inteiro(requisicao, "antes_de", erros, 1, Long.MAX_VALUE);
		Long limiteLido = inteiro(requisicao, "limite", erros, 1, 200);
		erros.lancarSeHouver();
		return new Filtros(usuario, dia(desde, "desde"), dia(ate, "ate"), antesDe, limiteLido == null ? 50 : limiteLido);
	}

	// --- parâmetros de consulta (o último valor vale, como no FastAPI) ---

	private static String ultimo(HttpServletRequest requisicao, String nome) {
		String[] valores = requisicao.getParameterValues(nome);
		return valores == null || valores.length == 0 ? null : valores[valores.length - 1];
	}

	private static JsonNode comoTexto(String valor) {
		return JSON.getNodeFactory().stringNode(valor);
	}

	private static String texto(HttpServletRequest requisicao, String nome, Erros erros, @Nullable Integer maximo, @Nullable String padrao) {
		String valor = ultimo(requisicao, nome);
		return valor == null ? null
				: Pydantic.texto(erros, Pydantic.loc("query", nome), comoTexto(valor), false, null, maximo, padrao);
	}

	private static Long inteiro(HttpServletRequest requisicao, String nome, Erros erros, long minimo, long maximo) {
		String valor = ultimo(requisicao, nome);
		return valor == null ? null : Pydantic.inteiroDeTexto(erros, Pydantic.loc("query", nome), valor, minimo, maximo);
	}

	/** O {@code date.fromisoformat} do Python 3.13 (nucleo/IsoDoPython); em branco é sem filtro. */
	private static LocalDate dia(String valor, String campo) {
		if (valor == null || PythonTexto.strip(valor).isEmpty()) {
			return null;
		}
		try {
			return IsoDoPython.data(PythonTexto.strip(valor));
		}
		catch (IllegalArgumentException invalida) {
			throw new ErroHttp(422, campo + " deve ser uma data AAAA-MM-DD");
		}
	}
}
