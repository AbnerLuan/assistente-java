package br.com.confirmia.assistente.logs.infra;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.logs.ItemDeLog;
import br.com.confirmia.assistente.logs.ParametrosDeLogs;

/** As consultas de log_servidor, com a mesma estratégia do listar_logs do Python. */
@Component
public class ConsultaDeLogs {

	static final int DIAS_RETENCAO = 7;
	private static final List<String> NIVEIS = List.of("INFO", "WARNING", "ERROR", "CRITICAL");
	private static final Map<String, List<String>> NIVEIS_A_PARTIR_DE = Map.of("INFO", NIVEIS,
			"WARNING", NIVEIS.subList(1, 4), "ERROR", NIVEIS.subList(2, 4));
	private static final DateTimeFormatter MILISSEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");
	private static final String COLUNAS = "SELECT id, criado_em, nivel, origem, mensagem, traceback FROM log_servidor WHERE ";
	private static final String FIM_SQL = " ORDER BY id DESC LIMIT ?";

	private final JdbcClient jdbc;
	private final Clock relogio;

	public ConsultaDeLogs(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public ZoneId zona() {
		return relogio.getZone();
	}

	public static String escaparLike(String texto) {
		return texto.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	/** Os itens (no máximo limite) e se há mais. `inicio`/`fim` já no formato gravado; dataSemHoraEmAte = ate sem hora. */
	public Pagina listar(ParametrosDeLogs p, String inicio, String fim, boolean ateSoComData) {
		var filtros = new ArrayList<String>();
		var params = new ArrayList<Object>();
		boolean semRegistros = false;
		// Spec O, O6: de um cliente só (a ficha, ou o filtro "por cliente"): o registro sem cliente (do sistema) e o de outro nunca entram
		if (p.clienteId() != null) {
			filtros.add("cliente_id = ?");
			params.add(p.clienteId());
		}
		// O período vira limites de id (o id cresce com o tempo): a consulta anda pela ordem de id e para no limite
		if (inicio != null) {
			Long menor = escalar("SELECT min(id) FROM log_servidor WHERE criado_em >= ?", inicio);
			if (menor == null) {
				semRegistros = true;
			}
			else {
				filtros.add("id >= ?");
				params.add(menor);
			}
		}
		String operadorFim = ateSoComData ? "<" : "<=";
		if (fim != null) {
			Long maior = escalar("SELECT max(id) FROM log_servidor WHERE criado_em " + operadorFim + " ?", fim);
			if (maior == null) {
				semRegistros = true;
			}
			else {
				filtros.add("id <= ?");
				params.add(maior);
			}
		}
		// O PostgreSQL não guarda NUL em texto (o gravador o escreve como barra-u-0000): um termo com NUL não casa com nada
		if ((p.origem() != null && p.origem().indexOf('\0') >= 0) || (p.busca() != null && p.busca().indexOf('\0') >= 0)) {
			semRegistros = true;
		}
		if (p.origem() != null && !p.origem().isEmpty() && !semRegistros) {
			filtros.add("origem ILIKE ? ESCAPE '\\'");
			params.add(escaparLike(p.origem()) + "%");
		}
		if (p.busca() != null && !p.busca().isEmpty() && !semRegistros) {
			filtros.add("(mensagem ILIKE ? ESCAPE '\\' OR traceback ILIKE ? ESCAPE '\\')");
			String padrao = "%" + escaparLike(p.busca()) + "%";
			params.add(padrao);
			params.add(padrao);
		}
		if (inicio != null) {
			filtros.add("criado_em >= ?");
			params.add(inicio);
		}
		if (fim != null) {
			filtros.add("criado_em " + operadorFim + " ?");
			params.add(fim);
		}
		if (p.antesDe() != null) {
			filtros.add("id < ?");
			params.add(p.antesDe());
		}
		List<ItemDeLog> linhas = new ArrayList<>();
		if (semRegistros) {
			// período sem nenhum registro: vazio, sem consultar
		}
		else if (p.nivel().equals("INFO")) {
			var onde = String.join(" AND ", filtros.isEmpty() ? List.of("TRUE") : filtros);
			linhas = consultar(COLUNAS + onde + FIM_SQL, params, p.limite() + 1);
		}
		else {
			// Um nível por consulta, pelo índice (nivel, id)
			var comNivel = new ArrayList<String>();
			comNivel.add("nivel = ?");
			comNivel.addAll(filtros);
			for (String nivel : NIVEIS_A_PARTIR_DE.get(p.nivel())) {
				var paramsNivel = new ArrayList<Object>();
				paramsNivel.add(nivel);
				paramsNivel.addAll(params);
				linhas.addAll(consultar(COLUNAS + String.join(" AND ", comNivel) + FIM_SQL, paramsNivel,
						p.limite() + 1));
			}
			linhas.sort(Comparator.comparingLong(ItemDeLog::id).reversed());
		}
		boolean mais = linhas.size() > p.limite();
		return new Pagina(mais ? linhas.subList(0, p.limite()) : linhas, mais);
	}

	/** As origens distintas dos últimos 7 dias, em ordem, até 500. */
	public List<String> origens() {
		return origens(null);
	}

	/** As origens dos registros de um cliente (spec O, O6); {@code null} = todos, inclusive os do sistema. */
	public List<String> origens(@Nullable Long clienteId) {
		String desde = LocalDateTime.now(relogio).minusDays(DIAS_RETENCAO).truncatedTo(ChronoUnit.MILLIS)
				.format(MILISSEGUNDOS);
		if (clienteId != null) {
			return jdbc.sql("SELECT DISTINCT origem FROM log_servidor WHERE criado_em >= ? AND cliente_id = ? ORDER BY origem LIMIT 500")
					.param(desde)
					.param(clienteId)
					.query(String.class)
					.list();
		}
		return jdbc.sql("SELECT DISTINCT origem FROM log_servidor WHERE criado_em >= ? ORDER BY origem LIMIT 500")
				.param(desde)
				.query(String.class)
				.list();
	}

	public record Pagina(List<ItemDeLog> itens, boolean mais) {
	}

	private List<ItemDeLog> consultar(String sql, List<Object> params, int limite) {
		var todos = new ArrayList<>(params);
		todos.add(limite);
		return new ArrayList<>(jdbc.sql(sql)
				.params(todos)
				.query((rs, n) -> new ItemDeLog(rs.getLong("id"), rs.getString("criado_em"), rs.getString("nivel"),
						rs.getString("origem"), rs.getString("mensagem"), rs.getString("traceback")))
				.list());
	}

	private Long escalar(String sql, Object param) {
		// min()/max() sem linhas devolve NULL; o extrator não aceita null, então volta num Optional
		return jdbc.sql(sql).param(param).query(rs -> {
			rs.next();
			long valor = rs.getLong(1);
			return rs.wasNull() ? Optional.<Long>empty() : Optional.of(valor);
		}).orElse(null);
	}
}
