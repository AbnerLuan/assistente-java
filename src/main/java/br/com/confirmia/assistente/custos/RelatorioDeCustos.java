package br.com.confirmia.assistente.custos;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.banco.SqlPortavel;

/**
 * Os relatórios de custos.py:98-188, só leitura de {@code uso}. O "dia" são os 10 primeiros caracteres de
 * {@code criado_em}, e as comparações são de texto, como no SQL do Python (um uso com data no futuro entra nos totais).
 */
@Component
public class RelatorioDeCustos {

	private static final int DIAS_DA_CONVERSA = 30;

	private final JdbcClient jdbc;
	private final Clock relogio;

	RelatorioDeCustos(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	public static LocalDate inicioDoMes(LocalDate hoje) {
		return hoje.withDayOfMonth(1);
	}

	/** O menor dos textos de data (comparação de texto, como o {@code min} escalar do SQLite fazia). */
	private static String primeiroDia(String primeiro, String... outros) {
		String menor = primeiro;
		for (String outro : outros) {
			if (outro.compareTo(menor) < 0) {
				menor = outro;
			}
		}
		return menor;
	}

	/** Os {@code dias} últimos dias, do mais antigo a hoje, em ISO. */
	public static List<String> diasDoPeriodo(LocalDate hoje, int dias) {
		var lista = new ArrayList<String>(dias);
		for (int i = dias - 1; i >= 0; i--) {
			lista.add(hoje.minusDays(i).toString());
		}
		return lista;
	}

	/** db.gasto_desde: custo da conversa a partir de {@code desde} ("" soma tudo). */
	public double gastoDesde(long conversaId, String desde) {
		// "" soma tudo: no PostgreSQL um texto vazio não é data (no SQLite era só o menor texto), então sem o filtro
		if (desde.isEmpty()) {
			return jdbc.sql("SELECT " + SqlPortavel.somaReal("custo_usd") + " FROM uso WHERE conversa_id = ?").param(conversaId)
					.query(Double.class).single();
		}
		return jdbc.sql("SELECT " + SqlPortavel.somaReal("custo_usd") + " FROM uso WHERE conversa_id = ? AND criado_em >= ?")
				.params(conversaId, desde)
				.query(Double.class)
				.single();
	}

	/** O detalhe da conversa leva o gasto de hoje e do mês. */
	public Map<String, Double> gastoDeHojeEDoMes(long conversaId) {
		LocalDate hoje = LocalDate.now(relogio);
		var gasto = new LinkedHashMap<String, Double>();
		gasto.put("custo_hoje", gastoDesde(conversaId, hoje.toString()));
		gasto.put("custo_mes", gastoDesde(conversaId, inicioDoMes(hoje).toString()));
		return gasto;
	}

	/** custo de cada dia de {@code dias} (em ordem), inclusive os zerados. */
	private List<Map<String, Object>> porDia(List<String> dias, Long conversaId) {
		String filtro = conversaId != null ? "AND conversa_id = ? " : "";
		var consulta = jdbc.sql("SELECT to_char(criado_em, 'YYYY-MM-DD') AS dia, " + SqlPortavel.somaReal("custo_usd") + " AS custo FROM uso "
				+ "WHERE criado_em >= ? " + filtro + "GROUP BY dia").param(dias.getFirst());
		if (conversaId != null) {
			consulta = consulta.param(conversaId);
		}
		var somas = new HashMap<String, Double>();
		consulta.query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
			somas.put(rs.getString("dia"), rs.getDouble("custo"));
		});
		var saida = new ArrayList<Map<String, Object>>(dias.size());
		for (String dia : dias) {
			var linha = new LinkedHashMap<String, Object>();
			linha.put("dia", dia);
			linha.put("custo", somas.getOrDefault(dia, 0.0));
			saida.add(linha);
		}
		return saida;
	}

	public Map<String, Object> resumoGeral(int dias) {
		LocalDate hoje = LocalDate.now(relogio);
		List<String> periodo = diasDoPeriodo(hoje, dias);
		String de = periodo.getFirst();
		String ate = periodo.getLast();
		String mes = inicioDoMes(hoje).toString();
		String semana = hoje.minusDays(6).toString();
		String dia = hoje.toString();
		Map<String, Object> totais = jdbc.sql("SELECT " + SqlPortavel.somaReal("CASE WHEN criado_em >= :dia THEN custo_usd END") + " AS hoje, "
				+ SqlPortavel.somaReal("CASE WHEN criado_em >= :semana THEN custo_usd END") + " AS semana, "
				+ SqlPortavel.somaReal("CASE WHEN criado_em >= :mes THEN custo_usd END") + " AS mes, "
				+ SqlPortavel.somaReal("CASE WHEN criado_em >= :de THEN custo_usd END") + " AS periodo "
				+ "FROM uso WHERE criado_em >= :desde")
				.param("dia", dia).param("semana", semana).param("mes", mes).param("de", de).param("desde", primeiroDia(de, mes, semana))
				.query((rs, n) -> {
					var m = new HashMap<String, Object>();
					for (String c : List.of("hoje", "semana", "mes", "periodo")) {
						m.put(c, rs.getDouble(c));
					}
					return (Map<String, Object>) m;
				}).single();
		// Conversa apagada continua aqui (uso não tem FK), com conversa_id e apelido null. Uma conversa recriada com o
		// mesmo jid é outra linha: o id dela é outro
		List<Map<String, Object>> porConversa = jdbc.sql("SELECT c.id AS conversa_id, u.jid, c.apelido, "
				+ SqlPortavel.somaReal("CASE WHEN u.criado_em >= :dia THEN u.custo_usd END") + " AS hoje, "
				+ SqlPortavel.somaReal("CASE WHEN u.criado_em >= :mes THEN u.custo_usd END") + " AS mes, "
				+ SqlPortavel.somaReal("CASE WHEN u.criado_em >= :de THEN u.custo_usd END") + " AS periodo, "
				+ "c.limite_diario_usd, c.id IS NULL AS apagada "
				+ "FROM uso u LEFT JOIN conversa c ON c.id = u.conversa_id "
				+ "WHERE u.criado_em >= :desde GROUP BY u.conversa_id, u.jid, c.id, c.apelido, c.limite_diario_usd "
				+ "ORDER BY periodo DESC, mes DESC, u.jid, u.conversa_id NULLS FIRST")
				.param("dia", dia).param("mes", mes).param("de", de).param("desde", primeiroDia(de, mes))
				.query((rs, n) -> {
					var linha = new LinkedHashMap<String, Object>();
					linha.put("conversa_id", rs.getObject("conversa_id"));
					linha.put("jid", rs.getString("jid"));
					linha.put("apelido", rs.getString("apelido"));
					linha.put("hoje", rs.getDouble("hoje"));
					linha.put("mes", rs.getDouble("mes"));
					linha.put("periodo", rs.getDouble("periodo"));
					double limite = rs.getDouble("limite_diario_usd");
					linha.put("limite_diario_usd", rs.wasNull() ? null : limite);
					linha.put("apagada", rs.getBoolean("apagada"));
					return (Map<String, Object>) linha;
				}).list();
		List<Map<String, Object>> porAgente = jdbc.sql("SELECT u.agente_id, a.nome, " + SqlPortavel.somaReal("u.custo_usd") + " AS periodo "
				+ "FROM uso u LEFT JOIN agente a ON a.id = u.agente_id "
				+ "WHERE u.criado_em >= ? GROUP BY u.agente_id, a.nome ORDER BY periodo DESC, u.agente_id NULLS FIRST")
				.param(de)
				.query((rs, n) -> {
					var linha = new LinkedHashMap<String, Object>();
					linha.put("agente_id", rs.getObject("agente_id"));
					linha.put("nome", rs.getString("nome"));
					linha.put("periodo", rs.getDouble("periodo"));
					return (Map<String, Object>) linha;
				}).list();
		List<Map<String, Object>> porModelo = jdbc.sql("SELECT modelo, " + SqlPortavel.somaReal("custo_usd") + " AS periodo, "
				+ "sum(tokens_entrada) AS tokens_entrada, sum(tokens_saida) AS tokens_saida, "
				+ "sum(tokens_cache_lido) AS tokens_cache_lido, sum(tokens_cache_gravado) AS tokens_cache_gravado, "
				+ "sum(buscas_web) AS buscas_web FROM uso WHERE criado_em >= ? GROUP BY modelo "
				+ "ORDER BY periodo DESC, modelo")
				.param(de)
				.query((rs, n) -> {
					var linha = new LinkedHashMap<String, Object>();
					linha.put("modelo", rs.getString("modelo"));
					linha.put("periodo", rs.getDouble("periodo"));
					for (String c : List.of("tokens_entrada", "tokens_saida", "tokens_cache_lido", "tokens_cache_gravado",
							"buscas_web")) {
						linha.put(c, rs.getObject(c));
					}
					return (Map<String, Object>) linha;
				}).list();
		var periodoTotal = new LinkedHashMap<String, Object>();
		periodoTotal.put("de", de);
		periodoTotal.put("ate", ate);
		periodoTotal.put("total", totais.get("periodo"));
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("hoje", totais.get("hoje"));
		resumo.put("ultimos_7_dias", totais.get("semana"));
		resumo.put("mes_atual", totais.get("mes"));
		resumo.put("periodo", periodoTotal);
		resumo.put("por_dia", porDia(periodo, null));
		resumo.put("por_conversa", porConversa);
		resumo.put("por_agente", porAgente);
		resumo.put("por_modelo", porModelo);
		return resumo;
	}

	/** resumo_da_conversa: hoje, mês, total, o limite e os últimos 30 dias, só da conversa. */
	public Map<String, Object> resumoDaConversa(long id, Double limiteDiarioUsd) {
		LocalDate hoje = LocalDate.now(relogio);
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("hoje", gastoDesde(id, hoje.toString()));
		resumo.put("mes", gastoDesde(id, inicioDoMes(hoje).toString()));
		resumo.put("total", gastoDesde(id, ""));
		resumo.put("limite_diario_usd", limiteDiarioUsd);
		resumo.put("por_dia", porDia(diasDoPeriodo(hoje, DIAS_DA_CONVERSA), id));
		return resumo;
	}
}
