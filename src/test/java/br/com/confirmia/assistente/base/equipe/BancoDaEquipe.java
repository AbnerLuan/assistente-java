package br.com.confirmia.assistente.base.equipe;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.ZoneId;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.cliente.ClienteNaConexao;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/** Um banco novo na V10 (sem membro nenhum) e o repositório da camada sobre o pool de produção da aplicação, para os testes de {@code base/equipe}. */
final class BancoDaEquipe implements AutoCloseable {

	static final ZoneId UTC = ZoneId.of("UTC");
	final Banco banco = PostgresDeTeste.migrado();
	final HikariDataSource pool = banco.poolSemClienteDaApp(UTC);
	final JdbcClient jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC)));
	final RepositorioDaEquipe repositorio = new RepositorioDaEquipe(jdbc, Clock.systemUTC());

	/** Roda como superusuário (passa por todo RLS): para semear e conferir. */
	void comoSuperusuario(String... comandos) {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	String texto(String consulta) {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Override
	public void close() {
		pool.close();
	}
}
