package br.com.confirmia.assistente.base.equipe.provisionamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * V29: a {@code painel_auditoria} só aceita inclusão (a aplicação recebe 42501 em {@code UPDATE} e {@code DELETE}); o login do usuário recusado só sai pela função
 * {@code equipe.anonimizar_login_da_auditoria}, que só vale na camada da equipe, para cliente encerrado com a recusa de 90 dias ou mais, e só mexe nas linhas do usuário.
 */
class AuditoriaSoInclusaoNoBancoTest {

	private static final String AGORA = "2026-06-01T12:00:00Z";

	/** Um cliente com usuário, ativação e duas linhas de auditoria do usuário (mais uma de outro usuário), com a situação e a recusa pedidas. */
	private static void semear(Banco banco, int id, String situacao, String recusadoEm) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (" + id + ", 'C" + id + "', '" + situacao + "')");
			s.execute("INSERT INTO painel_usuario (id, tenant_id, login, nome, senha_hash, criado_em, atualizado_em) VALUES (" + id + "1, " + id + ", 'a" + id
					+ "@exemplo.test', 'A', 'x', now(), now()), (" + id + "2, " + id + ", 'b" + id + "@exemplo.test', 'B', 'x', now(), now())");
			s.execute("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, recusado_em) VALUES (" + id + ", " + id
					+ "1, 'estetica', 'autocadastro', '2026-01-01T00:00:00Z', " + (recusadoEm == null ? "NULL" : "'" + recusadoEm + "'") + ")");
			s.execute("INSERT INTO painel_auditoria (tenant_id, usuario_id, login, metodo, rota, status, criado_em) VALUES "
					+ "(" + id + ", " + id + "1, 'a" + id + "@exemplo.test', 'PUT', '/r', 200, now()), (" + id + ", " + id + "1, 'a" + id
					+ "@exemplo.test', 'GET', '/r', 200, now()), "
					+ "(" + id + ", " + id + "2, 'b" + id + "@exemplo.test', 'GET', '/r', 200, now())");
		}
	}

	private static boolean anonimizar(DataSource fonte, long cliente, long usuario) throws SQLException {
		try (Connection c = fonte.getConnection(); var ps = c.prepareStatement("SELECT equipe.anonimizar_login_da_auditoria(?, ?, ?::timestamptz)")) {
			ps.setLong(1, cliente);
			ps.setLong(2, usuario);
			ps.setString(3, AGORA);
			try (var rs = ps.executeQuery()) {
				rs.next();
				return rs.getBoolean(1);
			}
		}
	}

	private static String escalar(Banco banco, String sql) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

	@Test
	void a_aplicacao_recebe_42501_em_update_e_delete_da_auditoria_mas_insere_e_le() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 2, "ativo", null);
		try (Connection c = banco.comoAppDoCliente(2).getConnection(); Statement s = c.createStatement()) {
			assertThat(s.executeUpdate(
					"INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, status, criado_em) VALUES (1, 'l', 'GET', '/r', 200, now())")).isEqualTo(1);
			try (var rs = s.executeQuery("SELECT count(*) FROM painel_auditoria")) {
				rs.next();
				assertThat(rs.getLong(1)).isEqualTo(4);
			}
			assertThatThrownBy(() -> s.executeUpdate("UPDATE painel_auditoria SET login = 'x'")).isInstanceOf(SQLException.class)
					.extracting(e -> ((SQLException) e).getSQLState()).isEqualTo("42501");
			assertThatThrownBy(() -> s.executeUpdate("UPDATE painel_auditoria SET status = 500 WHERE id = 1")).isInstanceOf(SQLException.class)
					.extracting(e -> ((SQLException) e).getSQLState()).isEqualTo("42501");
			assertThatThrownBy(() -> s.executeUpdate("DELETE FROM painel_auditoria")).isInstanceOf(SQLException.class)
					.extracting(e -> ((SQLException) e).getSQLState()).isEqualTo("42501");
		}
		assertThat(escalar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2")).isEqualTo("4");
	}

	@Test
	void a_funcao_anonimiza_so_o_usuario_pedido_de_cliente_encerrado_com_90_dias_de_recusa() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 2, "encerrado", "2026-01-01T00:00:00Z");
		assertThat(anonimizar(banco.comoAppNaCamada(), 2, 21)).isTrue();
		assertThat(escalar(banco, "SELECT string_agg(login, ',' ORDER BY id) FROM painel_auditoria WHERE tenant_id = 2"))
				.isEqualTo("usuario_expurgado:21,usuario_expurgado:21,b2@exemplo.test");
		// só o login muda: o resto da linha fica
		assertThat(escalar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2 AND metodo IN ('PUT', 'GET') AND rota = '/r' AND status = 200"))
				.isEqualTo("3");
		// repetir não faz mal
		assertThat(anonimizar(banco.comoAppNaCamada(), 2, 21)).isTrue();
	}

	@Test
	void a_funcao_recusa_cliente_ativo_recusa_recente_sem_recusa_e_usuario_de_outro_cliente() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 2, "ativo", "2026-01-01T00:00:00Z");
		semear(banco, 3, "encerrado", "2026-03-15T00:00:00Z");
		semear(banco, 4, "encerrado", null);
		semear(banco, 5, "encerrado", "2026-01-01T00:00:00Z");
		assertThat(anonimizar(banco.comoAppNaCamada(), 2, 21)).as("cliente ativo").isFalse();
		assertThat(anonimizar(banco.comoAppNaCamada(), 3, 31)).as("recusa de menos de 90 dias").isFalse();
		assertThat(anonimizar(banco.comoAppNaCamada(), 4, 41)).as("sem recusa gravada").isFalse();
		assertThat(anonimizar(banco.comoAppNaCamada(), 5, 21)).as("usuário de outro cliente").isFalse();
		assertThat(anonimizar(banco.comoAppNaCamada(), 5, 999)).as("usuário que não existe").isFalse();
		assertThat(escalar(banco, "SELECT count(*) FROM painel_auditoria WHERE login LIKE 'usuario_expurgado:%'")).isEqualTo("0");
	}

	@Test
	void a_funcao_fora_da_camada_devolve_falso_e_nada_muda() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 2, "encerrado", "2026-01-01T00:00:00Z");
		for (var fonte : new DataSource[]{banco.comoAppDoCliente(2), banco.comoAppSemCliente(), banco.comoAppComCamadaCrua("EQUIPE"),
				banco.comoAppComCamadaCrua(""),
				banco.comoAppComValorCru("2")}) {
			assertThat(anonimizar(fonte, 2, 21)).isFalse();
		}
		assertThat(escalar(banco, "SELECT count(*) FROM painel_auditoria WHERE login LIKE 'usuario_expurgado:%'")).isEqualTo("0");
	}

	@Test
	void a_funcao_e_do_resolvedor_com_search_path_fixo_e_sem_execute_para_public() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		assertThat(escalar(banco,
				"SELECT prosecdef::text || '|' || pg_get_userbyid(proowner) || '|' || proconfig::text FROM pg_proc WHERE proname = 'anonimizar_login_da_auditoria'"))
				.contains("true|").contains("search_path=pg_catalog, pg_temp");
		assertThat(escalar(banco, "SELECT proacl::text FROM pg_proc WHERE proname = 'anonimizar_login_da_auditoria'")).doesNotStartWith("{=X")
				.contains(PostgresDeTeste.APP + "=X");
		assertThat(
				escalar(banco, "SELECT has_function_privilege('public', 'equipe.anonimizar_login_da_auditoria(bigint, bigint, timestamptz)', 'EXECUTE')::text"))
				.isEqualTo("false");
		// DELETE e TRUNCATE de painel_auditoria nem para o resolvedor; UPDATE só na coluna login
		assertThat(escalar(banco,
				"SELECT string_agg(column_name || ':' || privilege_type, ',' ORDER BY column_name, privilege_type) FROM information_schema.column_privileges "
						+ "WHERE grantee = '" + br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres.PAPEL_RESOLVEDOR
						+ "' AND table_name = 'painel_auditoria' AND privilege_type = 'UPDATE'"))
				.isEqualTo("login:UPDATE");
	}
}
