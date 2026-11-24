package br.com.confirmia.assistente.base.teste;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;

/**
 * PostgreSQL real dos testes (Testcontainers): um {@code postgres:16-alpine} por JVM (começa no primeiro uso e o Ryuk o recolhe ao fim),
 * com os dois usuários da D2 criados uma vez: o dono do schema (só o Flyway e o migrador) e a aplicação (sem CREATE, sem BYPASSRLS), e a
 * extensão {@code unaccent} no {@code template1} (na produção, o script do servidor a cria como superusuário).
 * <p>
 * O schema (V1 a V3 do Flyway) é aplicado uma vez, num banco-modelo; {@link #migrado()} e o banco compartilhado da suíte são cópias dele
 * ({@code CREATE DATABASE ... TEMPLATE}), então nenhum teste roda DDL. Os testes de integração do Spring usam <b>um</b> banco por JVM
 * ({@link #compartilhado()}), limpo a cada teste por {@link #limpar()} ({@code TRUNCATE ... RESTART IDENTITY}). O container roda sem
 * {@code fsync}: é descartável. Senhas sintéticas, só para ele.
 */
public final class PostgresDeTeste {

	public static final String DONO = "assistente_dono";
	public static final String APP = "assistente_app";
	private static final String SENHA_DONO = "senha-sintetica-dono";
	private static final String SENHA_APP = "senha-sintetica-app";
	private static final AtomicInteger SEQUENCIA = new AtomicInteger();

	private static PostgreSQLContainer container;
	private static Banco modelo;
	private static Banco compartilhado;
	private static Connection conexaoDeLimpeza;
	private static String truncar;

	private PostgresDeTeste() {
	}

	/** Um banco do container: a URL e as duas conexões (dono e aplicação). */
	public record Banco(String url) {

		public DataSource comoDono() {
			return fonte(url, DONO, SENHA_DONO);
		}

		public DataSource comoApp() {
			return fonte(url, APP, SENHA_APP);
		}

		public String senhaDoDono() {
			return SENHA_DONO;
		}

		public String senhaDaApp() {
			return SENHA_APP;
		}

		/** Um pool de uma conexão da aplicação, configurado como o de produção (stringtype, fuso da sessão), com a leitura pela borda (D3). */
		public DataSource poolDaApp(java.time.ZoneId fuso) {
			return br.com.confirmia.assistente.base.banco.AdaptadorDaBorda.envolver(poolCruDaApp(fuso), fuso);
		}

		/** O mesmo pool, sem o adaptador da borda (o que o gravador de logs usa). */
		public com.zaxxer.hikari.HikariDataSource poolCruDaApp(java.time.ZoneId fuso) {
			var pool = new com.zaxxer.hikari.HikariDataSource();
			pool.setJdbcUrl(url);
			pool.setUsername(APP);
			pool.setPassword(SENHA_APP);
			br.com.confirmia.assistente.base.banco.ConfiguracaoDoBanco.configurar(pool, fuso);
			return pool;
		}

		/** Os argumentos de linha de comando de um {@code SpringApplication} que sobe contra este banco (a aplicação como APP). */
		public List<String> argumentosDoSpring() {
			return new ArrayList<>(List.of("--spring.datasource.url=" + url, "--spring.datasource.username=" + APP,
					"--spring.datasource.password=" + SENHA_APP));
		}
	}

	private static DataSource fonte(String url, String usuario, String senha) {
		var fonte = new PGSimpleDataSource();
		fonte.setUrl(url);
		fonte.setUser(usuario);
		fonte.setPassword(senha);
		return fonte;
	}

	private static synchronized PostgreSQLContainer postgres() {
		if (container == null) {
			// Descartável: sem fsync. Cada contexto do Spring em cache segura uma conexão (pool de 1): 300 sobram
			var novo = new PostgreSQLContainer("postgres:16-alpine").withCommand("postgres", "-c", "fsync=off", "-c", "synchronous_commit=off", "-c",
					"full_page_writes=off", "-c", "max_connections=300");
			novo.start();
			try (Connection c = superusuario(novo).getConnection(); Statement s = c.createStatement()) {
				s.execute("CREATE ROLE " + DONO + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD '" + SENHA_DONO + "'");
				s.execute("CREATE ROLE " + APP + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD '" + SENHA_APP + "'");
			}
			catch (SQLException erro) {
				novo.stop();
				throw new IllegalStateException("Não criou os usuários do PostgreSQL de teste", erro);
			}
			try (Connection c = superusuario(novo, "template1").getConnection(); Statement s = c.createStatement()) {
				// Na produção, o postgres-assistente.sh cria a extensão como superusuário em cada banco; aqui, uma vez no template de todos
				s.execute("CREATE EXTENSION IF NOT EXISTS unaccent");
				// SÓ NOS TESTES: as sementes herdadas do SQLite gravam 0/1 em coluna boolean (INSERT ... VALUES (1, 0), params int). Com o cast de
				// int para boolean em contexto de atribuição, o INSERT/UPDATE delas funciona; comparação (WHERE ativo = 1) e a aplicação em produção
				// seguem estritas (boolean de verdade, F1b D4). Não há esse cast no servidor de produção.
				s.execute("UPDATE pg_cast SET castcontext = 'a' WHERE castsource = 'int4'::regtype AND casttarget = 'bool'::regtype");
			}
			catch (SQLException erro) {
				novo.stop();
				throw new IllegalStateException("Não criou a extensão unaccent no PostgreSQL de teste", erro);
			}
			container = novo;
		}
		return container;
	}

	private static DataSource superusuario(PostgreSQLContainer c) {
		return fonte(c.getJdbcUrl(), c.getUsername(), c.getPassword());
	}

	private static DataSource superusuario(PostgreSQLContainer c, String banco) {
		return fonte(urlDoBanco(c.getJdbcUrl(), banco), c.getUsername(), c.getPassword());
	}

	/** Troca só o nome do banco na URL do container (jdbc:postgresql://host:porta/<banco>?...). */
	private static String urlDoBanco(String base, String nome) {
		int barra = base.indexOf('/', "jdbc:postgresql://".length());
		int consulta = base.indexOf('?', barra);
		return base.substring(0, barra + 1) + nome + (consulta < 0 ? "" : base.substring(consulta));
	}

	private static String nomeNovo() {
		return "teste_" + SEQUENCIA.incrementAndGet() + "_" + Long.toHexString(System.nanoTime());
	}

	/** Um banco novo e vazio, do dono do schema. */
	public static Banco vazio() {
		return criar(null);
	}

	private static Banco criar(String molde) {
		var c = postgres();
		String nome = nomeNovo();
		try (Connection conexao = superusuario(c).getConnection(); Statement s = conexao.createStatement()) {
			s.execute("CREATE DATABASE " + nome + " OWNER " + DONO + (molde == null ? "" : " TEMPLATE " + molde));
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não criou o banco de teste", erro);
		}
		return new Banco(urlDoBanco(c.getJdbcUrl(), nome));
	}

	private static synchronized Banco modelo() {
		if (modelo == null) {
			var banco = vazio();
			SchemaDoPostgres.aplicar(banco.comoDono(), APP);
			modelo = banco;
		}
		return modelo;
	}

	private static String nomeDoBanco(Banco banco) {
		String url = banco.url();
		int inicio = url.indexOf('/', "jdbc:postgresql://".length()) + 1;
		int fim = url.indexOf('?', inicio);
		return fim < 0 ? url.substring(inicio) : url.substring(inicio, fim);
	}

	/** Um banco novo com o Flyway já aplicado (V1 a V3) como dono: uma cópia do banco-modelo, sem rodar o Flyway de novo. */
	public static Banco migrado() {
		return criar(nomeDoBanco(modelo()));
	}

	/** O banco único dos testes de integração do Spring da JVM (migrado, limpo por {@link #limpar()}). */
	public static synchronized Banco compartilhado() {
		if (compartilhado == null) {
			compartilhado = migrado();
		}
		return compartilhado;
	}

	/** Aponta o contexto do Spring para o banco compartilhado (o usuário e a senha da aplicação estão no application.properties dos testes): o schema já está lá. */
	public static void propriedades(DynamicPropertyRegistry registro) {
		var banco = compartilhado();
		registro.add("spring.datasource.url", banco::url);
	}

	private static final List<String> TABELAS_FORA = new ArrayList<>();
	private static final List<String[]> GATILHOS = new ArrayList<>();

	/**
	 * Falha de teste: tira a tabela do caminho (renomeia como dono), como o {@code DROP TABLE} fazia no SQLite; o próximo {@link #limpar()}
	 * a devolve. Vale para o banco compartilhado.
	 */
	public static synchronized void tirarTabela(String tabela) {
		if (!TABELAS_FORA.contains(tabela)) {
			comoDono("ALTER TABLE " + tabela + " RENAME TO " + tabela + "__fora");
			TABELAS_FORA.add(tabela);
		}
	}

	/** Devolve uma tabela tirada por {@link #tirarTabela} antes do fim do teste. */
	public static synchronized void devolverTabela(String tabela) {
		if (TABELAS_FORA.remove(tabela)) {
			comoDono("ALTER TABLE " + tabela + "__fora RENAME TO " + tabela);
		}
	}

	/**
	 * Falha de teste: um gatilho que aborta com a mensagem, no lugar do {@code CREATE TRIGGER ... RAISE(ABORT, ...)} do SQLite. {@code quando}
	 * é, por exemplo, {@code BEFORE INSERT} ou {@code BEFORE UPDATE OF enviado_em}; {@code condicao} (pode ser nula) usa {@code NEW}; o
	 * próximo {@link #limpar()} o remove.
	 */
	public static synchronized void gatilho(String nome, String quando, String tabela, String condicao, String mensagem) {
		comoDono("CREATE FUNCTION f1c_" + nome + "() RETURNS trigger LANGUAGE plpgsql AS $f$ BEGIN RAISE EXCEPTION '" + mensagem.replace("'", "''")
				+ "'; END $f$");
		comoDono("CREATE TRIGGER " + nome + " " + quando + " ON " + tabela + " FOR EACH ROW " + (condicao == null ? "" : "WHEN (" + condicao + ") ")
				+ "EXECUTE FUNCTION f1c_" + nome + "()");
		GATILHOS.add(new String[]{nome, tabela});
	}

	/** Tira um gatilho criado por {@link #gatilho} antes do fim do teste (idempotente). */
	public static synchronized void removerGatilho(String nome) {
		for (var it = GATILHOS.iterator(); it.hasNext();) {
			String[] gatilho = it.next();
			if (gatilho[0].equals(nome)) {
				comoDono("DROP TRIGGER IF EXISTS " + nome + " ON " + gatilho[1]);
				comoDono("DROP FUNCTION IF EXISTS f1c_" + nome + "()");
				it.remove();
			}
		}
	}

	/**
	 * O que o {@code PRAGMA foreign_key_check} do SQLite conferia depois de um expurgo: no PostgreSQL a chave estrangeira é imposta em toda
	 * escrita (uma linha órfã nem chega a existir), então o que sobra a conferir é que nenhuma chave ficou sem validar. Vazio = tudo certo.
	 */
	public static synchronized List<String> chavesEstrangeirasSemValidar() {
		var nomes = new ArrayList<String>();
		try (Statement s = conexaoDoDono().createStatement();
				ResultSet rs = s.executeQuery("SELECT conname FROM pg_constraint WHERE contype = 'f' AND NOT convalidated")) {
			while (rs.next()) {
				nomes.add(rs.getString(1));
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não conferiu as chaves estrangeiras", erro);
		}
		return nomes;
	}

	/** Roda um comando como o dono do schema no banco compartilhado (só para a falha de teste). */
	public static synchronized void comoDono(String sql) {
		try {
			try (Statement s = conexaoDoDono().createStatement()) {
				s.execute(sql);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não rodou como dono: " + sql, erro);
		}
	}

	private static Connection conexaoDoDono() throws SQLException {
		if (conexaoDeLimpeza == null || conexaoDeLimpeza.isClosed()) {
			conexaoDeLimpeza = compartilhado().comoDono().getConnection();
			truncar = null;
		}
		return conexaoDeLimpeza;
	}

	/** Esvazia todas as tabelas do banco compartilhado e reinicia os ids ({@code TRUNCATE ... RESTART IDENTITY}), como o dono. */
	public static synchronized void limpar() {
		try {
			Connection dono = conexaoDoDono();
			// Devolve o que a falha do teste anterior tirou do lugar
			for (String[] gatilho : GATILHOS) {
				comoDono("DROP TRIGGER IF EXISTS " + gatilho[0] + " ON " + gatilho[1]);
				comoDono("DROP FUNCTION IF EXISTS f1c_" + gatilho[0] + "()");
			}
			GATILHOS.clear();
			for (String tabela : TABELAS_FORA) {
				comoDono("ALTER TABLE " + tabela + "__fora RENAME TO " + tabela);
			}
			TABELAS_FORA.clear();
			if (truncar == null) {
				var tabelas = new ArrayList<String>();
				try (Statement s = dono.createStatement();
						ResultSet rs = s.executeQuery("SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' "
								+ "ORDER BY tablename")) {
					while (rs.next()) {
						tabelas.add("\"" + rs.getString(1) + "\"");
					}
				}
				truncar = "TRUNCATE " + String.join(", ", tabelas) + " RESTART IDENTITY";
			}
			try (Statement s = dono.createStatement()) {
				s.execute(truncar);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não limpou o banco de teste", erro);
		}
	}
}
