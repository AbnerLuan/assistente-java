package br.com.confirmia.assistente.base.teste;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;

/**
 * PostgreSQL real dos testes da F1a (Testcontainers): um {@code postgres:16-alpine} por JVM (começa no primeiro uso e o Ryuk o recolhe ao
 * fim), com os dois usuários da D2 criados uma vez: o dono do schema (só o Flyway e o migrador) e a aplicação (sem CREATE, sem BYPASSRLS).
 * Cada teste ganha o próprio banco, dono = o dono do schema. Só os testes da F1a usam; o resto da suíte segue no SQLite até a F1c.
 * Senhas sintéticas, só para o container descartável.
 */
public final class PostgresDeTeste {

	public static final String DONO = "assistente_dono";
	public static final String APP = "assistente_app";
	private static final String SENHA_DONO = "senha-sintetica-dono";
	private static final String SENHA_APP = "senha-sintetica-app";
	private static final AtomicInteger SEQUENCIA = new AtomicInteger();

	private static PostgreSQLContainer container;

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
			var novo = new PostgreSQLContainer("postgres:16-alpine");
			novo.start();
			try (Connection c = superusuario(novo).getConnection(); Statement s = c.createStatement()) {
				s.execute("CREATE ROLE " + DONO + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD '" + SENHA_DONO + "'");
				s.execute("CREATE ROLE " + APP + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD '" + SENHA_APP + "'");
			}
			catch (SQLException erro) {
				novo.stop();
				throw new IllegalStateException("Não criou os usuários do PostgreSQL de teste", erro);
			}
			container = novo;
		}
		return container;
	}

	private static DataSource superusuario(PostgreSQLContainer c) {
		return fonte(c.getJdbcUrl(), c.getUsername(), c.getPassword());
	}

	/** Um banco novo e vazio, do dono do schema. */
	public static Banco vazio() {
		var c = postgres();
		String nome = "teste_" + SEQUENCIA.incrementAndGet() + "_" + Long.toHexString(System.nanoTime());
		try (Connection conexao = superusuario(c).getConnection(); Statement s = conexao.createStatement()) {
			s.execute("CREATE DATABASE " + nome + " OWNER " + DONO);
		}
		catch (SQLException erro) {
			throw new IllegalStateException("Não criou o banco de teste", erro);
		}
		// Troca só o nome do banco na URL do container (jdbc:postgresql://host:porta/<banco>?...)
		String base = c.getJdbcUrl();
		int barra = base.indexOf('/', "jdbc:postgresql://".length());
		int consulta = base.indexOf('?', barra);
		String url = base.substring(0, barra + 1) + nome + (consulta < 0 ? "" : base.substring(consulta));
		return new Banco(url);
	}

	/** Um banco novo com o Flyway já aplicado (V1 e V2) como dono. */
	public static Banco migrado() {
		var banco = vazio();
		SchemaDoPostgres.aplicar(banco.comoDono(), APP);
		return banco;
	}
}
