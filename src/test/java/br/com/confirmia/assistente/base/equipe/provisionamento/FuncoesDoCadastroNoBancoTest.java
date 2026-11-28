package br.com.confirmia.assistente.base.equipe.provisionamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec C, C2, D4, D22 no banco: as funções da verificação e da redefinição só fazem algo de dentro da camada da equipe; as tabelas da camada não respondem fora dela; a função da identidade
 * devolve só o tenant_id; nada disso tem EXECUTE para PUBLIC e as funções são do papel do resolvedor com search_path fixo.
 */
class FuncoesDoCadastroNoBancoTest {

	@Test
	void fora_da_camada_as_funcoes_nao_fazem_nada_e_as_tabelas_nao_respondem() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO equipe.cadastro (nome, email, criado_em) VALUES ('N', 'n@x.com', now())");
			s.execute(
					"INSERT INTO equipe.codigo (tipo, hash, cadastro_id, expira_em, criado_em) VALUES ('verificacao', 'h-secreto', 1, now() + interval '1 hour', now())");
		}
		for (var fonte : new javax.sql.DataSource[]{banco.comoApp(), banco.poolSemClienteDaApp(java.time.ZoneId.of("UTC"))}) {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
				try (var rs = s.executeQuery("SELECT count(*) FROM equipe.cadastro")) {
					rs.next();
					assertThat(rs.getLong(1)).as("a tabela da camada não responde fora dela").isZero();
				}
				try (var rs = s
						.executeQuery("SELECT count(*) FROM equipe.verificar_cadastro('h-secreto', 'x', now()::text, 'estetica', '[]'::jsonb, 'ip', 'ag')")) {
					rs.next();
					assertThat(rs.getLong(1)).isZero();
				}
				try (var rs = s.executeQuery("SELECT count(*) FROM equipe.redefinir_senha('h-secreto', 'x', now()::text)")) {
					rs.next();
					assertThat(rs.getLong(1)).isZero();
				}
			}
		}
		try (Connection c = banco.comoDonoNaCamada().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT usado_em IS NULL FROM equipe.codigo")) {
			rs.next();
			assertThat(rs.getBoolean(1)).as("o código não foi consumido").isTrue();
		}
	}

	@Test
	void as_funcoes_sao_do_resolvedor_com_search_path_fixo_e_sem_execute_para_public() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery(
						"SELECT p.proname, pg_get_userbyid(p.proowner), p.prosecdef, array_to_string(p.proconfig, ','), has_function_privilege('public', p.oid, 'EXECUTE') "
								+ "FROM pg_proc p WHERE p.proname IN ('verificar_cadastro', 'redefinir_senha', 'cliente_da_identidade') ORDER BY p.proname")) {
			int n = 0;
			while (rs.next()) {
				n++;
				assertThat(rs.getString(2)).isEqualTo("assistente_resolvedor");
				assertThat(rs.getBoolean(3)).isTrue();
				assertThat(rs.getString(4)).contains("search_path=pg_catalog, pg_temp");
				assertThat(rs.getBoolean(5)).as(rs.getString(1) + " sem EXECUTE para PUBLIC").isFalse();
			}
			assertThat(n).isEqualTo(3);
		}
	}

	@Test
	void a_identidade_do_usuario_e_unica_no_banco_todo_e_cliente_da_identidade_devolve_so_o_tenant() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, criado_em, atualizado_em) VALUES (7, 'a@x.com', 'A', 'h', now(), now())",
				"INSERT INTO identidade_do_usuario (usuario_id, tipo, valor, verificado_em, criado_em) VALUES (7, 'email', 'a@x.com', now(), now())");
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			try (var rs = s.executeQuery(
					"SELECT cliente_da_identidade('email', 'a@x.com'), cliente_da_identidade('email', 'b@x.com'), cliente_da_identidade('google', 'a@x.com')")) {
				rs.next();
				assertThat(rs.getLong(1)).isEqualTo(1);
				assertThat(rs.getObject(2)).isNull();
				assertThat(rs.getObject(3)).isNull();
			}
			s.execute("INSERT INTO cliente (id, nome) VALUES (2, 'Outro')");
		}
		assertThatThrownBy(() -> banco.semearComoDono(2,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, criado_em, atualizado_em) VALUES (8, 'b@x.com', 'B', 'h', now(), now())",
				"INSERT INTO identidade_do_usuario (usuario_id, tipo, valor, verificado_em, criado_em) VALUES (8, 'email', 'a@x.com', now(), now())"))
				.hasMessageContaining("identidade_do_usuario_valor_key");
	}
}
