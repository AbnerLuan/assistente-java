package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * A V42 (spec U5, lote 4, U9): "sem resposta agora" ganha a coluna própria na fotografia dos clientes. A coluna nasce anulável sobre a V41, sem mexer na fotografia que já existe (a linha
 * antiga fica com a coluna nula até a próxima volta) e sem tocar a política da camada da equipe nem os grants da aplicação. A volta (a imagem anterior sobe sobre a V42) está em
 * {@code VoltaDaV42ParaV41Test}.
 */
class MigracaoDaV42Test {

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void a_v42_acrescenta_a_coluna_anulavel_e_preserva_a_fotografia_antiga() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "41");
		var s = banco.comoSuperusuario();
		assertThat(um(s,
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'resumo_do_cliente' AND column_name = 'sem_resposta_agora'"))
				.as("a V41 ainda não tem a coluna").isEqualTo("0");
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V42 e a V43 são novas sobre a V41").isEqualTo(UltimaMigracao.TOTAL - 41);
		assertThat(um(s,
				"SELECT data_type || '/' || is_nullable FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = 'resumo_do_cliente' "
						+ "AND column_name = 'sem_resposta_agora'"))
				.isEqualTo("integer/YES");
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		// o RLS da camada da equipe segue ligado e forçado, e a aplicação continua só lendo, inserindo e atualizando
		assertThat(um(s, "SELECT relrowsecurity::text || '/' || relforcerowsecurity::text FROM pg_class WHERE oid = 'equipe.resumo_do_cliente'::regclass"))
				.isEqualTo("true/true");
		assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'equipe.resumo_do_cliente', 'DELETE')::text")).isEqualTo("false");
		assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'equipe.resumo_do_cliente', 'UPDATE')::text")).isEqualTo("true");
	}
}
