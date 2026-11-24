package br.com.confirmia.assistente.base.banco.migracao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * O que o migrador lê do PostgreSQL já migrado pelo Flyway: as tabelas e colunas (na ordem do schema), as colunas identity e a ordem em
 * que as tabelas podem ser gravadas (pais antes dos filhos; as FKs DEFERRABLE ficam de fora da ordem porque a transação as adia).
 */
record CatalogoDoDestino(Map<String, Tabela> tabelas, List<Tabela> ordem) {

	record Coluna(String nome, TipoDaColuna tipo, boolean identity) {

		/** O cast do parâmetro de texto para o tipo da coluna (json e jsonb não aceitam texto sem cast). */
		String marcador() {
			return tipo == TipoDaColuna.JSON ? "?::json" : tipo == TipoDaColuna.JSONB ? "?::jsonb" : "?";
		}
	}

	record Tabela(String nome, List<Coluna> colunas) {

		String citado() {
			return "\"" + nome + "\"";
		}
	}

	/** A tabela do Flyway não é dado da aplicação. */
	private static final String HISTORICO_DO_FLYWAY = "flyway_schema_history";

	static CatalogoDoDestino ler(Connection conexao) throws SQLException {
		var colunas = new TreeMap<String, List<Coluna>>();
		try (var s = conexao.createStatement();
				var rs = s.executeQuery("SELECT c.table_name, c.column_name, c.data_type, c.is_identity FROM information_schema.columns c "
						+ "JOIN information_schema.tables t ON t.table_schema = c.table_schema AND t.table_name = c.table_name "
						+ "WHERE c.table_schema = 'public' AND t.table_type = 'BASE TABLE' AND c.table_name <> '" + HISTORICO_DO_FLYWAY
						+ "' ORDER BY c.table_name, c.ordinal_position")) {
			while (rs.next()) {
				String tabela = rs.getString(1);
				String coluna = rs.getString(2);
				colunas.computeIfAbsent(tabela, k -> new ArrayList<>())
						.add(new Coluna(coluna, TipoDaColuna.doPostgres(rs.getString(3), tabela, coluna), "YES".equals(rs.getString(4))));
			}
		}
		if (colunas.isEmpty()) {
			throw new ErroDeMigracao("O destino não tem tabelas: rode o Flyway (V1 e V2) antes do migrador");
		}
		var tabelas = new LinkedHashMap<String, Tabela>();
		colunas.forEach((nome, lista) -> tabelas.put(nome, new Tabela(nome, List.copyOf(lista))));

		// filho -> pais, só das FKs não adiáveis e entre tabelas diferentes
		var pais = new TreeMap<String, Set<String>>();
		tabelas.keySet().forEach(t -> pais.put(t, new TreeSet<>()));
		try (var s = conexao.createStatement();
				var rs = s.executeQuery("SELECT cl.relname, pl.relname FROM pg_constraint k JOIN pg_class cl ON cl.oid = k.conrelid "
						+ "JOIN pg_class pl ON pl.oid = k.confrelid WHERE k.contype = 'f' AND NOT k.condeferrable "
						+ "AND k.connamespace = 'public'::regnamespace AND k.conrelid <> k.confrelid")) {
			while (rs.next()) {
				if (pais.containsKey(rs.getString(1)) && tabelas.containsKey(rs.getString(2))) {
					pais.get(rs.getString(1)).add(rs.getString(2));
				}
			}
		}
		var ordem = new ArrayList<String>();
		var restantes = new TreeSet<>(tabelas.keySet());
		while (!restantes.isEmpty()) {
			String proxima = restantes.stream().filter(candidata -> ordem.containsAll(pais.getOrDefault(candidata, Set.of()))).findFirst()
					.orElseThrow(() -> new ErroDeMigracao("Ciclo de chaves estrangeiras não adiáveis entre: " + restantes));
			ordem.add(proxima);
			restantes.remove(proxima);
		}
		return new CatalogoDoDestino(tabelas, ordem.stream().map(tabelas::get).toList());
	}
}
