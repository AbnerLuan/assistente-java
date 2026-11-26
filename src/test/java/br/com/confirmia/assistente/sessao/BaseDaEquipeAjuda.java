package br.com.confirmia.assistente.sessao;

import java.sql.Connection;
import java.sql.SQLException;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** SQL como dono do schema na camada da equipe, para os testes cuja base não é a {@link BaseDaEquipe} (o passe tem a {@code PasseBase}). */
final class BaseDaEquipeAjuda {

	private BaseDaEquipeAjuda() {
	}

	static void naEquipe(String... comandos) {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	static String naEquipeTexto(String consulta) {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery(consulta)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
