package br.com.confirmia.assistente.auditoria;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.tempo.IsoDoPython;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.erro.Pydantic;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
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

	private final JdbcClient jdbc;

	AuditoriaController(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@GetMapping("/api/auditoria")
	@ExigePermissao(funcao = CatalogoDePermissoes.MASTER)
	Map<String, Object> listar(HttpServletRequest requisicao) {
		var erros = new Erros();
		String usuario = texto(requisicao, "usuario", erros, null, PADRAO_USUARIO);
		String desde = texto(requisicao, "desde", erros, 10, null);
		String ate = texto(requisicao, "ate", erros, 10, null);
		Long antesDe = inteiro(requisicao, "antes_de", erros, 1, Long.MAX_VALUE);
		Long limiteLido = inteiro(requisicao, "limite", erros, 1, 200);
		erros.lancarSeHouver();
		long limite = limiteLido == null ? 50 : limiteLido;

		var filtros = new ArrayList<String>();
		var parametros = new ArrayList<Object>();
		if ("master".equals(usuario)) {
			filtros.add("usuario_id IS NULL");
		}
		else if (usuario != null) {
			filtros.add("usuario_id = ?");
			parametros.add(Long.parseLong(usuario));
		}
		LocalDate inicio = dia(desde, "desde");
		LocalDate fim = dia(ate, "ate");
		if (inicio != null) {
			filtros.add("criado_em >= ?");
			parametros.add(inicio.toString());
		}
		// 9999-12-31 não tem dia seguinte: é o mesmo que sem fim
		if (fim != null && fim.isBefore(LocalDate.of(9999, 12, 31))) {
			filtros.add("criado_em < ?");
			parametros.add(fim.plusDays(1).toString());
		}
		if (antesDe != null) {
			filtros.add("id < ?");
			parametros.add(antesDe);
		}
		parametros.add(limite);
		String onde = filtros.isEmpty() ? "" : " WHERE " + String.join(" AND ", filtros);
		List<Map<String, Object>> linhas = jdbc
				.sql("SELECT id, usuario_id, login, metodo, rota, alvo, status, criado_em FROM painel_auditoria" + onde
						+ " ORDER BY id DESC LIMIT ?")
				.params(parametros)
				.query((rs, i) -> {
					var linha = new LinkedHashMap<String, Object>();
					linha.put("id", rs.getLong("id"));
					long usuarioId = rs.getLong("usuario_id");
					linha.put("usuario_id", rs.wasNull() ? null : usuarioId);
					linha.put("login", rs.getString("login"));
					linha.put("metodo", rs.getString("metodo"));
					linha.put("rota", rs.getString("rota"));
					String alvo = rs.getString("alvo");
					linha.put("alvo", alvo == null || alvo.isEmpty() ? null : (JsonNode) JSON.readTree(alvo));
					linha.put("status", rs.getInt("status"));
					linha.put("criado_em", rs.getString("criado_em"));
					return (Map<String, Object>) linha;
				})
				.list();
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("itens", linhas);
		corpo.put("proximo", linhas.size() == limite ? linhas.getLast().get("id") : null);
		return corpo;
	}

	// --- parâmetros de consulta (o último valor vale, como no FastAPI) ---

	private static String ultimo(HttpServletRequest requisicao, String nome) {
		String[] valores = requisicao.getParameterValues(nome);
		return valores == null || valores.length == 0 ? null : valores[valores.length - 1];
	}

	private static JsonNode comoTexto(String valor) {
		return JSON.getNodeFactory().stringNode(valor);
	}

	private static String texto(HttpServletRequest requisicao, String nome, Erros erros, Integer maximo, String padrao) {
		String valor = ultimo(requisicao, nome);
		return valor == null ? null
				: Pydantic.texto(erros, Pydantic.loc("query", nome), comoTexto(valor), false, null, maximo, padrao);
	}

	private static Long inteiro(HttpServletRequest requisicao, String nome, Erros erros, long minimo, long maximo) {
		String valor = ultimo(requisicao, nome);
		return valor == null ? null : Pydantic.inteiro(erros, Pydantic.loc("query", nome), comoTexto(valor), minimo, maximo);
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
