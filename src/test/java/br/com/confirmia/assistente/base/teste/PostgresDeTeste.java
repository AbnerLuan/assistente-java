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
 * O schema (V1 a V6 do Flyway) é aplicado uma vez, num banco-modelo (a V3 antes, para o migrador do SQLite); {@link #migrado()} e o banco compartilhado da suíte são cópias dele
 * ({@code CREATE DATABASE ... TEMPLATE}), então nenhum teste roda DDL. Os testes de integração do Spring usam <b>um</b> banco por JVM
 * ({@link #compartilhado()}), limpo a cada teste por {@link #limpar()} ({@code TRUNCATE ... RESTART IDENTITY}). O container roda sem
 * {@code fsync}: é descartável. Senhas sintéticas, só para ele.
 */
public final class PostgresDeTeste {

	public static final String DONO = "assistente_dono";
	public static final String APP = "assistente_app";
	/** O cliente da instalação nos testes (V4 o cria com o id 1). */
	public static final long CLIENTE_DO_TESTE = 1;
	/** O dono da equipe nos testes (V10): o que a semente cria da ADMIN_PASSWORD do {@code application.properties} dos testes. */
	public static final String LOGIN_DO_DONO = "dono";
	public static final String SENHA_DO_DONO = "senha-admin-sintetica-dos-testes";
	private static volatile String hashDoDono;
	private static final String SENHA_DONO = "senha-sintetica-dono";
	private static final String SENHA_APP = "senha-sintetica-app";
	private static final AtomicInteger SEQUENCIA = new AtomicInteger();

	private static PostgreSQLContainer container;
	private static Banco modeloNaV3;
	private static Banco modelo;
	private static Banco compartilhado;
	private static Connection conexaoDeLimpeza;
	private static String truncar;

	private PostgresDeTeste() {
	}

	/** Um banco do container: a URL e as duas conexões (dono e aplicação). */
	public record Banco(String url) {

		/**
		 * O dono do schema no cliente 1 (spec F2a: a V5 força o RLS também para o dono, então DML precisa de {@code app.tenant_id}). O Flyway e o DDL
		 * não se importam com o cliente; para o dono sem cliente nenhum, {@link #comoDonoSemCliente()}.
		 */
		public DataSource comoDono() {
			return comoDonoDoCliente(CLIENTE_DO_TESTE);
		}

		public DataSource comoDonoDoCliente(long cliente) {
			return comCliente(fonte(url, DONO, SENHA_DONO), Long.toString(cliente));
		}

		public DataSource comoDonoSemCliente() {
			return fonte(url, DONO, SENHA_DONO);
		}

		/** A aplicação como o cliente 1 (o cliente da instalação, que os testes usam por padrão). */
		public DataSource comoApp() {
			return comoAppDoCliente(CLIENTE_DO_TESTE);
		}

		public DataSource comoAppDoCliente(long cliente) {
			return comCliente(fonte(url, APP, SENHA_APP), Long.toString(cliente));
		}

		/** A aplicação sem {@code app.tenant_id}: o banco não devolve linha de negócio nem aceita inserção (CAF2.5). */
		public DataSource comoAppSemCliente() {
			return fonte(url, APP, SENHA_APP);
		}

		/** A aplicação com um valor cru em {@code app.tenant_id} (para os casos de quebra: {@code 'abc'}, {@code ' 1'}, {@code '0'}). */
		public DataSource comoAppComValorCru(String valor) {
			return comCliente(fonte(url, APP, SENHA_APP), valor);
		}

		/**
		 * A aplicação na camada da equipe (spec F4, D2): {@code app.tenant_id} vazio e {@code app.camada = 'equipe'}: lê e grava as tabelas do schema
		 * {@code equipe} e não vê linha de negócio.
		 */
		public DataSource comoAppNaCamada() {
			return comChaves(fonte(url, APP, SENHA_APP), "", "equipe");
		}

		/** A aplicação com um valor cru em {@code app.camada} (os casos de quebra: {@code 'EQUIPE'}, {@code ' equipe'}, {@code 'equipe '}). */
		public DataSource comoAppComCamadaCrua(String valor) {
			return comChaves(fonte(url, APP, SENHA_APP), "", valor);
		}

		/** O dono do schema na camada da equipe (a linha de comando de recuperação e a semente por SQL): o RLS forçado vale para ele. */
		public DataSource comoDonoNaCamada() {
			return comChaves(fonte(url, DONO, SENHA_DONO), "", "equipe");
		}

		/** O superusuário do container neste banco (passa pelo RLS): só para conferir contagem e {@code tenant_id} de todas as linhas. */
		public DataSource comoSuperusuario() {
			var c = postgres();
			return fonte(url, c.getUsername(), c.getPassword());
		}

		/**
		 * Roda os comandos como o dono, numa transação, com {@code app.tenant_id} do cliente só nela ({@code SET LOCAL}): a semente de um cliente
		 * (o RLS forçado vale para o dono). {@code cliente} pode não existir ainda: para criá-lo, use o id dele.
		 */
		public void semearComoDono(long cliente, String... comandos) {
			try (Connection c = comoDonoSemCliente().getConnection()) {
				c.setAutoCommit(false);
				try (var definir = c.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
					definir.setString(1, Long.toString(cliente));
					definir.execute();
				}
				try (Statement s = c.createStatement()) {
					for (String comando : comandos) {
						s.execute(comando);
					}
				}
				c.commit();
			}
			catch (SQLException erro) {
				throw new IllegalStateException("Não semeou o cliente " + cliente + ": " + erro.getMessage(), erro);
			}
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

		/**
		 * O mesmo pool, sem o adaptador da borda (o que o gravador de logs usa). Cada conexão física já nasce no cliente 1 (a retirada de produção, que
		 * põe o cliente, é do {@code ClienteNaConexao}; aqui o teste não passa por ele).
		 */
		public com.zaxxer.hikari.HikariDataSource poolCruDaApp(java.time.ZoneId fuso) {
			var pool = poolSemClienteDaApp(fuso);
			pool.setConnectionInitSql(pool.getConnectionInitSql() + "; select set_config('app.tenant_id', '" + CLIENTE_DO_TESTE + "', false)");
			return pool;
		}

		/** O pool de produção da aplicação (uma conexão, fuso da sessão), sem cliente nenhum: quem o envolve em {@code ClienteNaConexao} o põe. */
		public com.zaxxer.hikari.HikariDataSource poolSemClienteDaApp(java.time.ZoneId fuso) {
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

	private static DataSource comChaves(DataSource destino, String tenant, String camada) {
		return new org.springframework.jdbc.datasource.DelegatingDataSource(destino) {
			@Override
			public Connection getConnection() throws SQLException {
				return definirChaves(super.getConnection(), tenant, camada);
			}

			@Override
			public Connection getConnection(String usuario, String senha) throws SQLException {
				return definirChaves(super.getConnection(usuario, senha), tenant, camada);
			}
		};
	}

	private static Connection definirChaves(Connection conexao, String tenant, String camada) throws SQLException {
		try (var comando = conexao.prepareStatement("select set_config('app.tenant_id', ?, false), set_config('app.camada', ?, false)")) {
			comando.setString(1, tenant);
			comando.setString(2, camada);
			comando.execute();
		}
		return conexao;
	}

	/** Um {@code DataSource} que põe {@code app.tenant_id} a cada conexão entregue (a conexão é do teste; ela não zera ao fechar). */
	private static DataSource comCliente(DataSource destino, String valor) {
		return new org.springframework.jdbc.datasource.DelegatingDataSource(destino) {
			@Override
			public Connection getConnection() throws SQLException {
				return definir(super.getConnection(), valor);
			}

			@Override
			public Connection getConnection(String usuario, String senha) throws SQLException {
				return definir(super.getConnection(usuario, senha), valor);
			}
		};
	}

	private static Connection definir(Connection conexao, String valor) throws SQLException {
		try (var comando = conexao.prepareStatement("select set_config('app.tenant_id', ?, false)")) {
			comando.setString(1, valor);
			comando.execute();
		}
		return conexao;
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
				// F2b: o dono das funções de resolução do cliente (o postgres-assistente.sh o cria na produção); o dono do schema precisa poder trocar
				// o dono da função para ele (a V6)
				s.execute("CREATE ROLE " + SchemaDoPostgres.PAPEL_RESOLVEDOR + " NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE BYPASSRLS");
				s.execute("GRANT " + SchemaDoPostgres.PAPEL_RESOLVEDOR + " TO " + DONO);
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
		// CREATE DATABASE ... TEMPLATE só roda com o modelo SEM nenhuma outra sessão: com várias JVMs ou threads criando cópias ao mesmo tempo, uma delas pode
		// pegar o modelo "em uso" (55006) por um instante, e o PostgreSQL manda tentar de novo. Só esse erro é repetido (até ~10 s); qualquer outro falha na hora
		for (int tentativa = 1;; tentativa++) {
			try (Connection conexao = superusuario(c).getConnection(); Statement s = conexao.createStatement()) {
				s.execute("CREATE DATABASE " + nome + " OWNER " + DONO + (molde == null ? "" : " TEMPLATE " + molde));
				break;
			}
			catch (SQLException erro) {
				if (!"55006".equals(erro.getSQLState()) || tentativa >= 100) {
					throw new IllegalStateException("Não criou o banco de teste", erro);
				}
				try {
					Thread.sleep(100);
				}
				catch (InterruptedException interrompido) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Não criou o banco de teste (interrompido)", interrompido);
				}
			}
		}
		return new Banco(urlDoBanco(c.getJdbcUrl(), nome));
	}

	/** O banco-modelo na V3 (o schema que o migrador do SQLite aplica, F2 D13): a V4 e a V5 vêm depois, sobre uma cópia dele. */
	private static synchronized Banco modeloNaV3() {
		if (modeloNaV3 == null) {
			var banco = vazio();
			SchemaDoPostgres.aplicarAte(banco.comoDonoSemCliente(), APP, "3");
			modeloNaV3 = banco;
		}
		return modeloNaV3;
	}

	private static synchronized Banco modelo() {
		if (modelo == null) {
			var banco = criar(nomeDoBanco(modeloNaV3()));
			SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), APP);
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

	/** Um banco novo com o Flyway já aplicado (V1 a V6) como dono: uma cópia do banco-modelo, sem rodar o Flyway de novo. */
	public static Banco migrado() {
		return criar(nomeDoBanco(modelo()));
	}

	/** Um banco novo no schema da V3 (o de hoje antes da F2: sem cliente nem RLS), para o migrador do SQLite e o ensaio da V4 e da V5. */
	public static Banco migradoNaV3() {
		return criar(nomeDoBanco(modeloNaV3()));
	}

	/** O banco único dos testes de integração do Spring da JVM (migrado, limpo por {@link #limpar()}). */
	public static synchronized Banco compartilhado() {
		if (compartilhado == null) {
			var banco = migrado();
			semearODono(banco);
			compartilhado = banco;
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
			// no cliente 1: o DML do dono (a V5 força o RLS para ele) é o do cliente da instalação
			conexaoDeLimpeza = compartilhado().comoDono().getConnection();
			truncar = null;
		}
		return conexaoDeLimpeza;
	}

	/**
	 * Devolve o que a falha do teste tirou do lugar (tabela renomeada, gatilho). Roda ao fim de cada teste ({@link ClienteDoTeste}): o contexto do Spring do
	 * PRÓXIMO teste sobe antes do {@link #limpar()} dele, e a conferência de subida (ConferenciaDoIsolamento) leria uma tabela fora do lugar.
	 */
	public static synchronized void restaurarFalhas() {
		if (GATILHOS.isEmpty() && TABELAS_FORA.isEmpty()) {
			return;
		}
		for (String[] gatilho : GATILHOS) {
			comoDono("DROP TRIGGER IF EXISTS " + gatilho[0] + " ON " + gatilho[1]);
			comoDono("DROP FUNCTION IF EXISTS f1c_" + gatilho[0] + "()");
		}
		GATILHOS.clear();
		for (String tabela : TABELAS_FORA) {
			comoDono("ALTER TABLE " + tabela + "__fora RENAME TO " + tabela);
		}
		TABELAS_FORA.clear();
	}

	/** O hash da {@link #SENHA_DO_DONO}, calculado uma vez (o scrypt custa ~100 ms): vale para todos os bancos de teste. */
	private static String hashDoDono() {
		if (hashDoDono == null) {
			hashDoDono = br.com.confirmia.assistente.base.seguranca.SenhaScrypt.gerarHash(SENHA_DO_DONO);
		}
		return hashDoDono;
	}

	/**
	 * Põe no banco o membro {@code dono} que a semente da subida criaria da ADMIN_PASSWORD dos testes (id 1, ativo, versão 1): é o que o {@code admin}
	 * dos testes de hoje passa a ser (spec F4, D6). Esvazia antes a camada da equipe.
	 */
	public static void semearODono(Banco banco) {
		try (Connection c = banco.comoDonoNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(
					"TRUNCATE equipe.membro, equipe.ativacao, equipe.pagamento, equipe.assinatura, equipe.plano, equipe.conta, equipe.evento_asaas RESTART IDENTITY CASCADE");
			try (var inserir = c.prepareStatement("INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) "
					+ "VALUES (?, 'Administrador', ?, 'dono', FALSE, now(), now())")) {
				inserir.setString(1, LOGIN_DO_DONO);
				inserir.setString(2, hashDoDono());
				inserir.executeUpdate();
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não semeou o dono da equipe: " + erro.getMessage(), erro);
		}
	}

	/** O mesmo dono, na conexão de limpeza do banco compartilhado (sem abrir conexão nova por teste): abre a camada só nesta operação e a fecha. */
	private static void semearODonoNaConexao(Connection dono, String hash) throws SQLException {
		try (Statement s = dono.createStatement()) {
			s.execute("select set_config('app.camada', 'equipe', false)");
			try {
				s.execute(
						"TRUNCATE equipe.membro, equipe.ativacao, equipe.pagamento, equipe.assinatura, equipe.plano, equipe.conta, equipe.evento_asaas RESTART IDENTITY CASCADE");
				try (var inserir = dono.prepareStatement("INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) "
						+ "VALUES (?, 'Administrador', ?, 'dono', FALSE, now(), now())")) {
					inserir.setString(1, LOGIN_DO_DONO);
					inserir.setString(2, hash);
					inserir.executeUpdate();
				}
				// Volta às camadas da IA da carga da V34: sai o que o teste publicou e os rascunhos
				s.execute("DELETE FROM equipe.ia_regras_fixas_versao WHERE versao > 1");
				s.execute("DELETE FROM equipe.ia_modelo_segmento_versao WHERE NOT (segmento = 'estetica' AND versao = 1)");
				s.execute("DELETE FROM equipe.ia_rascunho");
			}
			finally {
				s.execute("select set_config('app.camada', '', false)");
			}
		}
	}

	/**
	 * O dono do banco compartilhado com a senha que o contexto de teste usa na ADMIN_PASSWORD (a semente da subida a criaria assim). A padrão já está lá
	 * ({@link #limpar}); outra (um contexto com {@code assistente.teste.senha-do-dono} próprio) troca o hash do dono.
	 */
	public static synchronized void semearODonoComSenha(String senha) {
		if (senha == null || senha.isBlank() || senha.equals(SENHA_DO_DONO)) {
			return;
		}
		String hash = br.com.confirmia.assistente.base.seguranca.SenhaScrypt.gerarHash(senha);
		try {
			Connection dono = conexaoDoDono();
			try (Statement s = dono.createStatement()) {
				s.execute("select set_config('app.camada', 'equipe', false)");
				try (var troca = dono.prepareStatement("UPDATE equipe.membro SET senha_hash = ? WHERE papel = 'dono'")) {
					troca.setString(1, hash);
					troca.executeUpdate();
				}
				finally {
					s.execute("select set_config('app.camada', '', false)");
				}
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não trocou a senha do dono da equipe: " + erro.getMessage(), erro);
		}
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
				// As tabelas da camada da equipe (V10 a V14) apontam para cliente: o TRUNCATE de cliente as exige no mesmo comando
				try (Statement s = dono.createStatement();
						ResultSet rs = s.executeQuery("SELECT tablename FROM pg_tables WHERE schemaname = 'equipe' ORDER BY tablename")) {
					while (rs.next()) {
						// As camadas da IA (V34) trazem a versão 1 da migração: não se truncam, só se desfaz o que o teste publicou (semearODonoNaConexao)
						if (!rs.getString(1).startsWith("ia_")) {
							tabelas.add("equipe.\"" + rs.getString(1) + "\"");
						}
					}
				}
				truncar = "TRUNCATE " + String.join(", ", tabelas) + " RESTART IDENTITY";
			}
			try (Statement s = dono.createStatement()) {
				s.execute(truncar);
				// O cliente da instalação (V4) volta com o banco limpo; o próximo id é o 2. O dono está no cliente 1 (a política do cliente é por id)
				s.execute("INSERT INTO cliente (id, nome) VALUES (" + CLIENTE_DO_TESTE + ", 'Cliente da instalação')");
				s.execute("SELECT setval(pg_get_serial_sequence('cliente', 'id'), " + CLIENTE_DO_TESTE + ")");
				// A V8 (F3b) semeia o cliente da instalação sem limite (os três NULL): produção idêntica, e nenhum teste esbarra nos padrões
				s.execute("INSERT INTO limite_do_cliente (tenant_id) VALUES (" + CLIENTE_DO_TESTE + ")");
			}
			// A camada da equipe volta com o dono da semente (id 1, versão 1): quem muda a senha ou desativa o dono não vaza para o teste seguinte
			semearODonoNaConexao(dono, hashDoDono());
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não limpou o banco de teste", erro);
		}
	}
}
