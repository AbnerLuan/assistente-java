package br.com.confirmia.assistente.base.banco.migracao;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Savepoint;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.postgresql.util.PSQLException;
import org.sqlite.SQLiteConfig;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.banco.migracao.CatalogoDoDestino.Coluna;
import br.com.confirmia.assistente.base.banco.migracao.CatalogoDoDestino.Tabela;
import br.com.confirmia.assistente.base.banco.migracao.ConversaoDeValor.ForaDoTipo;

/**
 * Migra um SQLite v17 (aberto só para leitura) para um PostgreSQL vazio já migrado pelo Flyway (spec F1a, D3). Sem Spring e sem subir a
 * aplicação. Numa transação só, como o dono do schema: recusa destino com dados antes de gravar, converte cada valor para o tipo da coluna
 * (valor fora do tipo falha com tabela, linha e coluna, nunca descarta), preserva os ids e acerta as sequências, e antes do commit confere
 * contagem e hash de todas as linhas dos dois lados: divergência desfaz tudo. Pula {@code historico_migrado}, {@code schema_migracao} e as
 * chaves {@code migracao_v1*} da {@code meta} (o v1 do Python saiu, D4). Nada do conteúdo das linhas vai para mensagem ou saída.
 */
public final class MigradorDoSqlite {

	public static final int VERSAO_DO_SCHEMA_DE_ORIGEM = 17;

	private static final Set<String> PULADAS = Set.of("schema_migracao", "historico_migrado");
	private static final String PREFIXO_DA_META_DO_V1 = "migracao_v1";
	private static final int LOTE = 500;

	private MigradorDoSqlite() {
	}

	/** Uma linha da conferência: contagem e hash de uma tabela, na origem e no destino. */
	public record LinhaDaConferencia(String tabela, long origem, long destino, String hashOrigem, String hashDestino) {

		public boolean ok() {
			return origem == destino && hashOrigem.equals(hashDestino);
		}
	}

	/** A conferência de todas as tabelas. Só contagens e hashes. */
	public record Conferencia(List<LinhaDaConferencia> tabelas) {

		public boolean ok() {
			return tabelas.stream().allMatch(LinhaDaConferencia::ok);
		}

		public long totalDeLinhas() {
			return tabelas.stream().mapToLong(LinhaDaConferencia::destino).sum();
		}

		/** Uma linha por tabela: nome, contagens, hashes e o veredito. */
		public String texto() {
			var saida = new StringBuilder();
			for (var l : tabelas) {
				saida.append(String.format("%-30s origem=%d destino=%d hash_origem=%s hash_destino=%s %s%n", l.tabela(), l.origem(), l.destino(),
						l.hashOrigem().substring(0, 16), l.hashDestino().substring(0, 16), l.ok() ? "OK" : "DIVERGE"));
			}
			return saida.toString();
		}
	}

	/**
	 * Copia o SQLite para o destino e devolve a conferência (já com o commit feito). Qualquer falha desfaz a transação e lança
	 * {@link ErroDeMigracao}.
	 *
	 * @param fuso o fuso em que a instalação gravou as datas sem deslocamento (PESSOAL: UTC; ATENDIMENTO: America/Sao_Paulo)
	 */
	public static Conferencia migrar(Path sqlite, DataSource destino, ZoneId fuso) {
		if (!Files.isRegularFile(sqlite)) {
			throw new ErroDeMigracao("O arquivo do SQLite de origem não existe");
		}
		var config = new SQLiteConfig();
		config.setReadOnly(true);
		try (Connection origem = DriverManager.getConnection("jdbc:sqlite:" + sqlite.toAbsolutePath(), config.toProperties());
				Connection pg = destino.getConnection()) {
			pg.setAutoCommit(false);
			try {
				Conferencia conferencia = copiar(origem, pg, fuso);
				if (!conferencia.ok()) {
					throw new ErroDeMigracao("A conferência divergiu; nada foi gravado:\n" + conferencia.texto());
				}
				pg.commit();
				return conferencia;
			}
			catch (RuntimeException | SQLException erro) {
				pg.rollback();
				throw erro;
			}
		}
		catch (SQLException erro) {
			throw erroDoBanco("Falha no banco", erro);
		}
	}

	private static Conferencia copiar(Connection origem, Connection pg, ZoneId fuso) throws SQLException {
		conferirVersaoDaOrigem(origem);
		var catalogo = CatalogoDoDestino.ler(pg);
		conferirAsTabelas(origem, catalogo);
		conferirDestinoVazio(pg, catalogo);

		try (Statement s = pg.createStatement()) {
			// A FK de mensagem para o pedido é DEFERRABLE (as duas tabelas se apontam): vale no fim da cópia
			s.execute("SET CONSTRAINTS ALL DEFERRED");
		}
		var daOrigem = new ArrayList<DaOrigem>();
		for (Tabela tabela : catalogo.ordem()) {
			long contagem = contar(origem, tabela);
			daOrigem.add(new DaOrigem(tabela, contagem, copiarTabela(origem, pg, tabela, fuso)));
		}
		try (Statement s = pg.createStatement()) {
			s.execute("SET CONSTRAINTS ALL IMMEDIATE");
		}
		catch (SQLException erro) {
			throw erroDoBanco("Chave estrangeira violada pelos dados da origem (há linha filha sem pai)", erro);
		}
		acertarAsSequencias(origem, pg, catalogo);

		var linhas = new ArrayList<LinhaDaConferencia>();
		for (DaOrigem lida : daOrigem) {
			var doDestino = lerDoDestino(pg, lida.tabela(), fuso);
			linhas.add(new LinhaDaConferencia(lida.tabela().nome(), lida.contagem(), doDestino.linhas(), lida.hash().hex(), doDestino.hash().hex()));
		}
		return new Conferencia(List.copyOf(linhas));
	}

	/** O que a cópia de uma tabela devolveu da origem: a contagem (do SQLite) e o hash das linhas lidas. */
	private record DaOrigem(Tabela tabela, long contagem, FormaCanonica.HashDaTabela hash) {
	}

	private static void conferirVersaoDaOrigem(Connection origem) throws SQLException {
		try (Statement s = origem.createStatement();
				var rs = s.executeQuery("SELECT max(versao) FROM schema_migracao")) {
			int versao = rs.next() ? rs.getInt(1) : 0;
			if (versao != VERSAO_DO_SCHEMA_DE_ORIGEM) {
				throw new ErroDeMigracao("O SQLite de origem está na versão " + versao + " do schema; o migrador lê só a " + VERSAO_DO_SCHEMA_DE_ORIGEM);
			}
		}
		catch (SQLException semTabela) {
			throw new ErroDeMigracao("O SQLite de origem não tem schema_migracao: não é um banco do assistente na versão " + VERSAO_DO_SCHEMA_DE_ORIGEM);
		}
	}

	/** As tabelas e colunas da origem são exatamente as do destino (menos as puladas): nada some em silêncio nem fica sem lugar. */
	private static void conferirAsTabelas(Connection origem, CatalogoDoDestino catalogo) throws SQLException {
		var daOrigem = new TreeSet<String>();
		try (Statement s = origem.createStatement();
				var rs = s.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'")) {
			while (rs.next()) {
				daOrigem.add(rs.getString(1));
			}
		}
		daOrigem.removeAll(PULADAS);
		var soNaOrigem = new TreeSet<>(daOrigem);
		soNaOrigem.removeAll(catalogo.tabelas().keySet());
		var soNoDestino = new TreeSet<>(catalogo.tabelas().keySet());
		soNoDestino.removeAll(daOrigem);
		if (!soNaOrigem.isEmpty() || !soNoDestino.isEmpty()) {
			throw new ErroDeMigracao("As tabelas da origem e do destino não batem: só na origem " + soNaOrigem + ", só no destino " + soNoDestino);
		}
		for (Tabela tabela : catalogo.tabelas().values()) {
			var colunasDaOrigem = new TreeSet<String>();
			try (Statement s = origem.createStatement();
					var rs = s.executeQuery("SELECT name FROM pragma_table_info('" + tabela.nome() + "')")) {
				while (rs.next()) {
					colunasDaOrigem.add(rs.getString(1));
				}
			}
			var colunasDoDestino = tabela.colunas().stream().map(Coluna::nome).collect(Collectors.toCollection(TreeSet::new));
			if (!colunasDaOrigem.equals(colunasDoDestino)) {
				var soNaOrigemC = new TreeSet<>(colunasDaOrigem);
				soNaOrigemC.removeAll(colunasDoDestino);
				var soNoDestinoC = new TreeSet<>(colunasDoDestino);
				soNoDestinoC.removeAll(colunasDaOrigem);
				throw new ErroDeMigracao("As colunas de " + tabela.nome() + " não batem: só na origem " + soNaOrigemC + ", só no destino " + soNoDestinoC);
			}
		}
	}

	private static void conferirDestinoVazio(Connection pg, CatalogoDoDestino catalogo) throws SQLException {
		var comDados = new ArrayList<String>();
		for (Tabela tabela : catalogo.tabelas().values()) {
			try (Statement s = pg.createStatement(); var rs = s.executeQuery("SELECT EXISTS (SELECT 1 FROM " + tabela.citado() + ")")) {
				rs.next();
				if (rs.getBoolean(1)) {
					comDados.add(tabela.nome());
				}
			}
		}
		if (!comDados.isEmpty()) {
			throw new ErroDeMigracao("O destino já tem dados (tabelas " + comDados + "): o migrador só grava em banco vazio; nada foi gravado");
		}
	}

	/** O filtro da origem: da {@code meta}, fora as chaves do v1 do Python (D4). */
	private static String filtro(Tabela tabela) {
		return tabela.nome().equals("meta")
				? " WHERE chave IS NULL OR substr(chave, 1, " + PREFIXO_DA_META_DO_V1.length() + ") <> '" + PREFIXO_DA_META_DO_V1 + "'"
				: "";
	}

	private static long contar(Connection origem, Tabela tabela) throws SQLException {
		try (Statement s = origem.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM " + tabela.citado() + filtro(tabela))) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static String colunas(Tabela tabela) {
		return tabela.colunas().stream().map(c -> "\"" + c.nome() + "\"").collect(Collectors.joining(", "));
	}

	private static FormaCanonica.HashDaTabela copiarTabela(Connection origem, Connection pg, Tabela tabela, ZoneId fuso) throws SQLException {
		var hash = new FormaCanonica.HashDaTabela();
		var tipos = tabela.colunas().stream().map(Coluna::tipo).toList();
		String insert = "INSERT INTO " + tabela.citado() + " (" + colunas(tabela) + ") VALUES ("
				+ tabela.colunas().stream().map(CatalogoDoDestino.Coluna::marcador).collect(Collectors.joining(", ")) + ")";
		try (Statement leitura = origem.createStatement();
				var rs = leitura.executeQuery("SELECT rowid, " + colunas(tabela) + " FROM " + tabela.citado() + filtro(tabela) + " ORDER BY rowid");
				PreparedStatement gravacao = pg.prepareStatement(insert)) {
			var lote = new ArrayList<Linha>();
			while (rs.next()) {
				long rowid = rs.getLong(1);
				var valores = new @Nullable Object[tipos.size()];
				var paraOHash = new @Nullable Object[tipos.size()];
				for (int i = 0; i < valores.length; i++) {
					Coluna coluna = tabela.colunas().get(i);
					Object cru = rs.getObject(i + 2);
					if (cru instanceof String texto && texto.indexOf('�') >= 0) {
						// o driver troca byte inválido por U+FFFD em silêncio: só os bytes dizem se o U+FFFD estava lá
						conferirUtf8(rs.getBytes(i + 2), tabela, rowid, coluna);
					}
					try {
						valores[i] = ConversaoDeValor.converter(coluna.tipo(), cru, fuso);
						// a data entra no hash como o texto da origem mais o instante: o texto tem de voltar igual pela borda e o instante (em microssegundos), também
						paraOHash[i] = coluna.tipo() == TipoDaColuna.INSTANTE && cru != null ? cru + "|" + valores[i] : valores[i];
					}
					catch (ForaDoTipo fora) {
						throw new ErroDeMigracao(
								"Valor fora do tipo na tabela " + tabela.nome() + ", linha (rowid) " + rowid + ", coluna " + coluna.nome() + ": "
										+ fora.getMessage() + " (o conteúdo não é mostrado)");
					}
				}
				hash.somar(tipos, paraOHash);
				lote.add(new Linha(rowid, Arrays.asList(valores)));
				if (lote.size() == LOTE) {
					gravar(pg, gravacao, tabela, lote);
					lote.clear();
				}
			}
			if (!lote.isEmpty()) {
				gravar(pg, gravacao, tabela, lote);
			}
		}
		return hash;
	}

	private static void conferirUtf8(byte @Nullable [] bytes, Tabela tabela, long rowid, Coluna coluna) {
		if (bytes == null) {
			return;
		}
		try {
			StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes));
		}
		catch (CharacterCodingException invalido) {
			throw new ErroDeMigracao("Texto com bytes UTF-8 inválidos na tabela " + tabela.nome() + ", linha (rowid) " + rowid + ", coluna "
					+ coluna.nome() + " (o conteúdo não é mostrado)");
		}
	}

	private static void ligar(PreparedStatement ps, int posicao, TipoDaColuna tipo, @Nullable Object valor) throws SQLException {
		if (valor == null) {
			ps.setNull(posicao, Types.NULL);
			return;
		}
		switch (tipo) {
			case TEXTO -> ps.setString(posicao, (String) valor);
			case DATA -> ps.setObject(posicao, java.time.LocalDate.parse((String) valor));
			case INTEIRO -> ps.setLong(posicao, (Long) valor);
			case BOOLEANO -> ps.setBoolean(posicao, (Boolean) valor);
			case REAL -> ps.setDouble(posicao, (Double) valor);
			case INSTANTE -> ps.setObject(posicao, OffsetDateTime.ofInstant((Instant) valor, ZoneOffset.UTC));
			case JSON, JSONB -> ps.setString(posicao, ((ConversaoDeValor.Json) valor).texto());
		}
	}

	/** Uma linha lida da origem, já convertida: o rowid (para a mensagem de erro) e os valores no tipo do destino. */
	private record Linha(long rowid, List<@Nullable Object> valores) {
	}

	/**
	 * Grava o lote em uma ida ao banco. Se algo falha, desfaz até o ponto de salvamento e regrava linha a linha para achar a que falhou: o
	 * driver não diz com segurança qual do lote foi, e a mensagem precisa do id.
	 */
	private static void gravar(Connection pg, PreparedStatement gravacao, Tabela tabela, List<Linha> lote) throws SQLException {
		Savepoint ponto = pg.setSavepoint();
		try {
			for (Linha linha : lote) {
				ligar(gravacao, tabela, linha.valores());
				gravacao.addBatch();
			}
			gravacao.executeBatch();
			pg.releaseSavepoint(ponto);
		}
		catch (SQLException lotePerdido) {
			gravacao.clearBatch();
			pg.rollback(ponto);
			for (Linha linha : lote) {
				try {
					ligar(gravacao, tabela, linha.valores());
					gravacao.executeUpdate();
				}
				catch (SQLException daLinha) {
					throw erroDoBanco("Falha ao gravar na tabela " + tabela.nome() + ", linha (rowid) " + linha.rowid(), daLinha);
				}
			}
			throw erroDoBanco("Falha ao gravar um lote da tabela " + tabela.nome(), lotePerdido);
		}
	}

	private static void ligar(PreparedStatement ps, Tabela tabela, List<@Nullable Object> valores) throws SQLException {
		for (int i = 0; i < valores.size(); i++) {
			ligar(ps, i + 1, tabela.colunas().get(i).tipo(), valores.get(i));
		}
	}

	/**
	 * A mensagem com o que o PostgreSQL diz da falha sem o conteúdo: o SQLSTATE, a restrição e a coluna. O texto e o DETAIL do servidor citam
	 * valores da linha e ficam de fora.
	 */
	private static ErroDeMigracao erroDoBanco(String contexto, SQLException erro) {
		PSQLException pg = erro instanceof PSQLException p ? p : erro.getCause() instanceof PSQLException p ? p
				: erro.getNextException() instanceof PSQLException p ? p : null;
		var mensagem = new StringBuilder(contexto);
		if (pg != null && pg.getServerErrorMessage() != null) {
			var servidor = pg.getServerErrorMessage();
			mensagem.append(" (SQLSTATE ").append(servidor.getSQLState());
			if (servidor.getConstraint() != null) {
				mensagem.append(", restrição ").append(servidor.getConstraint());
			}
			if (servidor.getColumn() != null) {
				mensagem.append(", coluna ").append(servidor.getColumn());
			}
			mensagem.append(')');
		}
		else if (erro.getSQLState() != null) {
			mensagem.append(" (SQLSTATE ").append(erro.getSQLState()).append(')');
		}
		return new ErroDeMigracao(mensagem.toString());
	}

	/** Cada coluna identity passa a gerar a partir do maior id gravado (ou do último que o AUTOINCREMENT do SQLite já tinha usado). */
	private static void acertarAsSequencias(Connection origem, Connection pg, CatalogoDoDestino catalogo) throws SQLException {
		Map<String, Long> autoincremento = new HashMap<>();
		try (Statement s = origem.createStatement();
				var existe = s.executeQuery("SELECT 1 FROM sqlite_master WHERE name = 'sqlite_sequence'")) {
			if (existe.next()) {
				try (Statement seq = origem.createStatement(); var rs = seq.executeQuery("SELECT name, seq FROM sqlite_sequence")) {
					while (rs.next()) {
						autoincremento.put(rs.getString(1), rs.getLong(2));
					}
				}
			}
		}
		for (Tabela tabela : catalogo.tabelas().values()) {
			for (Coluna coluna : tabela.colunas()) {
				if (!coluna.identity()) {
					continue;
				}
				long maior;
				try (Statement s = pg.createStatement();
						var rs = s.executeQuery("SELECT coalesce(max(\"" + coluna.nome() + "\"), 0) FROM " + tabela.citado())) {
					rs.next();
					maior = rs.getLong(1);
				}
				long proximo = Math.max(maior, autoincremento.getOrDefault(tabela.nome(), 0L));
				if (proximo > 0) {
					try (PreparedStatement ps = pg.prepareStatement("SELECT setval(pg_get_serial_sequence(?, ?), ?, true)")) {
						ps.setString(1, "public." + tabela.citado());
						ps.setString(2, coluna.nome());
						ps.setLong(3, proximo);
						ps.execute();
					}
				}
			}
		}
	}

	private record DoDestino(long linhas, FormaCanonica.HashDaTabela hash) {
	}

	/** Lê a tabela de volta do PostgreSQL e calcula a mesma forma canônica da origem. */
	private static DoDestino lerDoDestino(Connection pg, Tabela tabela, ZoneId fuso) throws SQLException {
		var hash = new FormaCanonica.HashDaTabela();
		var tipos = tabela.colunas().stream().map(Coluna::tipo).toList();
		long contagem;
		try (Statement s = pg.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM " + tabela.citado())) {
			rs.next();
			contagem = rs.getLong(1);
		}
		try (Statement s = pg.createStatement()) {
			s.setFetchSize(1000);
			try (var rs = s.executeQuery("SELECT " + colunas(tabela) + " FROM " + tabela.citado())) {
				while (rs.next()) {
					var valores = new @Nullable Object[tipos.size()];
					for (int i = 0; i < valores.length; i++) {
						valores[i] = valorDoDestino(rs, i + 1, tabela.nome(), tabela.colunas().get(i), fuso);
					}
					hash.somar(tipos, valores);
				}
			}
		}
		return new DoDestino(contagem, hash);
	}

	private static @Nullable Object valorDoDestino(java.sql.ResultSet rs, int posicao, String tabela, Coluna coluna, ZoneId fuso) throws SQLException {
		TipoDaColuna tipo = coluna.tipo();
		Object valor = switch (tipo) {
			case TEXTO, DATA, JSON, JSONB -> rs.getString(posicao);
			case INTEIRO -> rs.getLong(posicao);
			case BOOLEANO -> rs.getBoolean(posicao);
			case REAL -> rs.getDouble(posicao);
			case INSTANTE -> {
				OffsetDateTime data = rs.getObject(posicao, OffsetDateTime.class);
				yield data == null ? null
						: AdaptadorDaBorda.textoDaData(tabela, coluna.nome(), data.toInstant(), fuso) + "|" + data.toInstant();
			}
		};
		if (rs.wasNull() || valor == null) {
			return null;
		}
		return tipo == TipoDaColuna.JSONB ? ConversaoDeValor.canonicoDoJson((String) valor) : valor;
	}
}
