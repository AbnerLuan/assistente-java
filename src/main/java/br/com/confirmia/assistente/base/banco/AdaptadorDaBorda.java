package br.com.confirmia.assistente.base.banco;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Set;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.postgresql.PGResultSetMetaData;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * A borda do banco (spec F1c, D3): o contrato da API continua com os tipos do SQLite, e o PostgreSQL guarda tipos de verdade. Este
 * adaptador do {@code DataSource} (um proxy de conexão, comando e {@code ResultSet}) devolve, <b>num lugar só</b>:
 * <ul>
 * <li>data ({@code timestamptz}) como o texto de hoje, no fuso da instalação: {@code uuuu-MM-dd'T'HH:mm:ss} em geral e
 * {@code .SSS} em {@code log_servidor.criado_em} (quando o milissegundo não é zero: a linha de segundos exatos volta como foi escrita);</li>
 * <li>{@code date} como {@code uuuu-MM-dd} (só {@code conversa.limite_avisado_em});</li>
 * <li>{@code json} e {@code jsonb} como {@code String} (o texto guardado);</li>
 * <li>{@code bigint} em {@code getObject} como {@code Integer} quando cabe e {@code Long} quando não (o que o SQLite devolvia);</li>
 * <li>{@code boolean} como {@code Integer} 0/1 em {@code getObject}/{@code getInt}/{@code getLong}/{@code getShort}/{@code getString} (o que os
 * mapas genéricos do JSON da API mostram hoje); {@code getBoolean} segue devolvendo {@code boolean}.</li>
 * </ul>
 * Assim os {@code getString} de data, os mappers genéricos ({@code listOfRows}, {@code SELECT *}), os casts e os {@code compareTo} de texto
 * continuam certos sem mexer em cada leitura. A escrita não passa por aqui: o texto sem fuso que o código já manda é lido pelo servidor no
 * fuso da sessão ({@code stringtype=unspecified} e o mesmo fuso, ver {@link ConfiguracaoDoBanco}).
 */
public final class AdaptadorDaBorda {

	static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	static final DateTimeFormatter MILISSEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");
	/** Os métodos da conexão que vão à rede (o resto é local). */
	private static final Set<String> PEDE_A_REDE_CONEXAO = Set.of("commit", "rollback", "setAutoCommit", "setSavepoint", "releaseSavepoint", "setReadOnly",
			"setTransactionIsolation");
	private static final Integer UM = 1;
	private static final Integer ZERO = 0;
	private static final Set<String> COM_MILISSEGUNDOS = Set.of("log_servidor.criado_em");

	private AdaptadorDaBorda() {
	}

	/** O {@code DataSource} que devolve conexões da borda; fecha o destino junto, se ele fecha. */
	public static DataSource envolver(DataSource destino, ZoneId fuso) {
		return new DataSourceDaBorda(destino, fuso);
	}

	static final class DataSourceDaBorda extends DelegatingDataSource implements AutoCloseable {

		private final ZoneId fuso;

		DataSourceDaBorda(DataSource destino, ZoneId fuso) {
			super(destino);
			this.fuso = fuso;
		}

		@Override
		public Connection getConnection() throws SQLException {
			boolean interrompida = Thread.interrupted();
			try {
				return conexao(super.getConnection(), fuso);
			}
			finally {
				if (interrompida) {
					Thread.currentThread().interrupt();
				}
			}
		}

		@Override
		public Connection getConnection(String usuario, String senha) throws SQLException {
			boolean interrompida = Thread.interrupted();
			try {
				return conexao(super.getConnection(usuario, senha), fuso);
			}
			finally {
				if (interrompida) {
					Thread.currentThread().interrupt();
				}
			}
		}

		@Override
		public void close() throws Exception {
			if (getTargetDataSource() instanceof AutoCloseable fechavel) {
				fechavel.close();
			}
		}
	}

	/**
	 * O texto que a borda devolve para uma data da coluna {@code tabela.coluna} no fuso da instalação. É a regra da leitura e também a da
	 * conferência do migrador: o texto da origem só migra se voltar igual por aqui.
	 */
	public static String textoDaData(String tabela, String coluna, java.time.Instant instante, ZoneId fuso) {
		boolean comMilissegundos = COM_MILISSEGUNDOS.contains(tabela + "." + coluna) && instante.get(java.time.temporal.ChronoField.MILLI_OF_SECOND) != 0;
		return instante.atZone(fuso).toLocalDateTime().format(comMilissegundos ? MILISSEGUNDOS : SEGUNDOS);
	}

	// --- proxies ---

	private static Connection conexao(Connection alvo, ZoneId fuso) {
		return (Connection) Proxy.newProxyInstance(AdaptadorDaBorda.class.getClassLoader(), new Class<?>[]{Connection.class},
				(proxy, metodo, args) -> {
					Object resultado = PEDE_A_REDE_CONEXAO.contains(metodo.getName()) ? semInterrupcao(alvo, metodo, args) : chamar(alvo, metodo, args);
					if (resultado instanceof Statement comando) {
						return switch (metodo.getName()) {
							case "createStatement" -> comando(comando, Statement.class, fuso);
							case "prepareStatement" -> comando(comando, PreparedStatement.class, fuso);
							case "prepareCall" -> comando(comando, CallableStatement.class, fuso);
							default -> resultado;
						};
					}
					return resultado;
				});
	}

	private static Object comando(Statement alvo, Class<?> interfaceDoComando, ZoneId fuso) {
		return Proxy.newProxyInstance(AdaptadorDaBorda.class.getClassLoader(), new Class<?>[]{interfaceDoComando}, (proxy, metodo, args) -> {
			Object resultado = metodo.getName().startsWith("execute") ? semInterrupcao(alvo, metodo, args) : chamar(alvo, metodo, args);
			if (resultado instanceof ResultSet rs && !"getConnection".equals(metodo.getName())) {
				return resultado(rs, fuso);
			}
			// identidade de propósito: o comando devolve a si mesmo (ex.: getStatement/encadeamento) e o proxy deve ser devolvido no lugar
			@SuppressWarnings("ReferenceEquality")
			boolean eOProprioComando = resultado == alvo;
			if (eOProprioComando) {
				return proxy;
			}
			return resultado;
		});
	}

	private static ResultSet resultado(ResultSet alvo, ZoneId fuso) {
		return (ResultSet) Proxy.newProxyInstance(AdaptadorDaBorda.class.getClassLoader(), new Class<?>[]{ResultSet.class},
				new LeituraDaBorda(alvo, fuso));
	}

	/**
	 * O JDBC do SQLite ignorava a interrupção da thread; o do PostgreSQL, numa thread virtual, fecha o socket se a bandeira está levantada
	 * (e a gravação devida depois do envio, garantia 8, falharia no desligamento). A borda guarda a bandeira durante a chamada que vai à rede
	 * e a devolve depois: o pedido de parada continua valendo para quem o lê.
	 */
	private static @Nullable Object semInterrupcao(Object alvo, Method metodo, Object @Nullable [] args) throws Throwable {
		boolean interrompida = Thread.interrupted();
		try {
			return chamar(alvo, metodo, args);
		}
		finally {
			if (interrompida) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static @Nullable Object chamar(Object alvo, Method metodo, Object @Nullable [] args) throws Throwable {
		try {
			return metodo.invoke(alvo, args);
		}
		catch (InvocationTargetException erro) {
			throw erro.getCause();
		}
	}

	// --- a leitura ---

	private enum Tipo {
		NENHUM, DATA, DATA_COM_MILISSEGUNDOS, DIA, JSON, BOOLEANO, INTEIRO
	}

	private static final class LeituraDaBorda implements InvocationHandler {

		private final ResultSet alvo;
		private final ZoneId fuso;
		private Tipo @Nullable [] tipos;

		LeituraDaBorda(ResultSet alvo, ZoneId fuso) {
			this.alvo = alvo;
			this.fuso = fuso;
		}

		@Override
		public @Nullable Object invoke(Object proxy, Method metodo, Object @Nullable [] args) throws Throwable {
			if (args != null && args.length == 1) {
				switch (metodo.getName()) {
					case "getString", "getObject", "getInt", "getLong", "getShort" -> {
						int coluna = args[0] instanceof Integer i ? i : alvo.findColumn((String) args[0]);
						Tipo tipo = tipo(coluna);
						// o inteiro só muda em getObject; getInt e getLong já devolvem o que se pede
						if (tipo != Tipo.NENHUM && (tipo != Tipo.INTEIRO || "getObject".equals(metodo.getName()))) {
							return converter(metodo.getName(), coluna, tipo);
						}
					}
					default -> {
					}
				}
			}
			return chamar(alvo, metodo, args);
		}

		private @Nullable Object converter(String leitura, int coluna, Tipo tipo) throws SQLException {
			return switch (tipo) {
				case DATA, DATA_COM_MILISSEGUNDOS -> {
					OffsetDateTime data = alvo.getObject(coluna, OffsetDateTime.class);
					if (data == null) {
						yield null;
					}
					// log_servidor.criado_em: o gravador sempre escreve .SSS, mas a linha semeada com segundos exatos volta como foi escrita (golden);
					// o milissegundo zero sai sem fração, o resto com .SSS
					boolean comMilissegundos = tipo == Tipo.DATA_COM_MILISSEGUNDOS && data.getNano() / 1_000_000 != 0;
					yield data.atZoneSameInstant(fuso).toLocalDateTime().format(comMilissegundos ? MILISSEGUNDOS : SEGUNDOS);
				}
				case DIA, JSON -> alvo.getString(coluna);
				case INTEIRO -> {
					// o SQLite devolvia Integer quando o valor cabe e Long quando não: os mapas genéricos e os casts de hoje contam com isso
					long valor = alvo.getLong(coluna);
					if (alvo.wasNull()) {
						yield null;
					}
					yield valor >= Integer.MIN_VALUE && valor <= Integer.MAX_VALUE ? (Object) Integer.valueOf((int) valor) : (Object) Long.valueOf(valor);
				}
				case BOOLEANO -> {
					Object valor = alvo.getObject(coluna);
					Integer numero = valor == null ? null : ((Boolean) valor) ? UM : ZERO;
					yield switch (leitura) {
						case "getObject" -> numero;
						case "getString" -> numero == null ? null : numero.toString();
						case "getLong" -> numero == null ? 0L : (long) numero;
						case "getShort" -> numero == null ? (short) 0 : (short) (int) numero;
						default -> numero == null ? 0 : numero;
					};
				}
				case NENHUM -> throw new IllegalStateException();
			};
		}

		/** O tipo de cada coluna, lido uma vez por ResultSet. */
		private Tipo tipo(int coluna) throws SQLException {
			Tipo[] lidos = tipos;
			if (lidos == null) {
				ResultSetMetaData meta = alvo.getMetaData();
				lidos = new Tipo[meta.getColumnCount() + 1];
				for (int i = 1; i < lidos.length; i++) {
					lidos[i] = tipoDe(meta, i);
				}
				tipos = lidos;
			}
			return coluna >= 1 && coluna < lidos.length ? lidos[coluna] : Tipo.NENHUM;
		}

		private static Tipo tipoDe(ResultSetMetaData meta, int coluna) throws SQLException {
			return switch (meta.getColumnTypeName(coluna)) {
				case "timestamptz" -> COM_MILISSEGUNDOS.contains(origem(meta, coluna)) ? Tipo.DATA_COM_MILISSEGUNDOS : Tipo.DATA;
				case "date" -> Tipo.DIA;
				case "json", "jsonb" -> Tipo.JSON;
				case "bool" -> Tipo.BOOLEANO;
				case "int8" -> Tipo.INTEIRO;
				default -> Tipo.NENHUM;
			};
		}

		/** {@code tabela.coluna} de origem (vazio para coluna calculada): a regra do formato é por coluna. */
		private static String origem(ResultSetMetaData meta, int coluna) {
			try {
				var pg = meta.unwrap(PGResultSetMetaData.class);
				String tabela = pg.getBaseTableName(coluna);
				String nome = pg.getBaseColumnName(coluna);
				return tabela == null || nome == null ? "" : tabela + "." + nome;
			}
			catch (SQLException | RuntimeException semOrigem) {
				return "";
			}
		}
	}
}
