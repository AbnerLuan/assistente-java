package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAU5.17.8 e a V43 (spec U5 lote 6, U17): a tabela {@code conversa_leitura} nasce vazia sobre a V41 sem mexer no que existe, com RLS forçada e a política padrão, chave
 * {@code (tenant_id, conversa_id, usuario_id)}, cascata ao apagar a conversa ou o usuário, e o banco recusa linha do cliente errado, de conversa ou de usuário de outro cliente. A volta
 * para a imagem anterior é o elo 43 -> 42 do atualizar-java.sh (conferido por deploy/tests, test_flyway_no_rollback.py).
 */
class MigracaoDaV43Test {

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void executar(DataSource fonte, String... comandos) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** Um número, uma conversa e um usuário, todos do cliente dado e com os ids dados. */
	private static void semear(br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco banco, long cliente, long id) {
		banco.semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + id + ", 'inst-" + id + "', 'n', now())",
				"INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (" + id + ", " + id + ", 'j-" + id + "', 'individual', now())",
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, criado_em, atualizado_em) VALUES (" + id + ", 'u" + id
						+ "', 'n', 'h', now(), now())");
	}

	@Test
	void cau5_17_8_a_tabela_nasce_vazia_sobre_a_v41_com_rls_forcada() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "41");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT to_regclass('public.conversa_leitura') IS NULL")).as("antes da V43 a tabela não existe").isEqualTo("t");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V43 é nova sobre a V41").isGreaterThanOrEqualTo(1);

		assertThat(Integer.parseInt(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success"))).isGreaterThanOrEqualTo(43);
		assertThat(um(s, "SELECT count(*) FROM conversa_leitura")).isEqualTo("0");
		assertThat(um(s, "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'conversa_leitura'::regclass")).isEqualTo("t");
		assertThat(um(s, "SELECT count(*) FROM pg_policy WHERE polrelid = 'conversa_leitura'::regclass AND polname = 'isolamento_por_cliente'")).isEqualTo("1");
		assertThat(um(s, "SELECT string_agg(a.attname, ',' ORDER BY k.ord) FROM pg_index i CROSS JOIN LATERAL unnest(i.indkey) WITH ORDINALITY k(attnum, ord) "
				+ "JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = k.attnum WHERE i.indrelid = 'conversa_leitura'::regclass AND i.indisprimary"))
				.as("a chave é (cliente, conversa, usuário)").isEqualTo("tenant_id,conversa_id,usuario_id");
		for (String privilegio : new String[]{"SELECT", "INSERT", "UPDATE", "DELETE"}) {
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'conversa_leitura', '" + privilegio + "')")).as(privilegio)
					.isEqualTo("t");
		}
		assertThat(um(s, "SELECT coalesce(bool_or(a.grantee = 0), false) FROM pg_class c, aclexplode(c.relacl) a WHERE c.oid = 'conversa_leitura'::regclass"))
				.as("o público não alcança").isEqualTo("f");
	}

	@Test
	void cada_cliente_so_ve_e_so_grava_a_marca_do_proprio_e_a_chave_nao_repete() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		semear(banco, 1, 101);
		semear(banco, 2, 201);
		var comoA = banco.comoAppDoCliente(1);
		var comoB = banco.comoAppDoCliente(2);
		executar(comoA, "INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (101, 101, 5, now())");
		executar(comoB, "INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (201, 201, 7, now())");

		assertThat(um(comoA, "SELECT count(*) FROM conversa_leitura")).isEqualTo("1");
		assertThat(um(comoB, "SELECT lida_ate_mensagem_id FROM conversa_leitura")).isEqualTo("7");
		assertThat(um(banco.comoSuperusuario(), "SELECT count(*) FROM conversa_leitura")).isEqualTo("2");

		assertThatThrownBy(
				() -> executar(comoA, "INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (101, 101, 6, now())"))
				.as("uma linha por conversa e usuário").hasMessageContaining("conversa_leitura_pkey");
		assertThatThrownBy(() -> executar(comoA, "INSERT INTO conversa_leitura (tenant_id, conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) "
				+ "VALUES (2, 201, 201, 1, now())")).as("a política recusa linha do outro cliente").hasMessageContaining("row-level security");
		assertThatThrownBy(
				() -> executar(comoA, "INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (201, 101, 1, now())"))
				.as("conversa de outro cliente: a chave estrangeira composta recusa").hasMessageContaining("violates foreign key");
		assertThatThrownBy(
				() -> executar(comoA, "INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (101, 201, 1, now())"))
				.as("usuário de outro cliente").hasMessageContaining("violates foreign key");
		assertThatThrownBy(() -> executar(comoA, "UPDATE conversa_leitura SET lida_ate_mensagem_id = -1")).as("a marca não é negativa")
				.hasMessageContaining("check constraint");
		executar(comoA, "UPDATE conversa_leitura SET lida_ate_mensagem_id = 9 WHERE conversa_id = 201");
		assertThat(um(comoB, "SELECT lida_ate_mensagem_id FROM conversa_leitura")).as("o cliente A não altera a marca de B").isEqualTo("7");
	}

	@Test
	void a_marca_cai_com_a_conversa_ou_com_o_usuario() {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 1, 101);
		semear(banco, 1, 102);
		var s = banco.comoSuperusuario();
		executar(banco.comoAppDoCliente(1), "INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (101, 101, 1, now())",
				"INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (102, 101, 1, now())",
				"INSERT INTO conversa_leitura (conversa_id, usuario_id, lida_ate_mensagem_id, lida_em) VALUES (102, 102, 1, now())");
		assertThat(um(s, "SELECT count(*) FROM conversa_leitura")).isEqualTo("3");
		executar(s, "DELETE FROM conversa WHERE id = 101");
		assertThat(um(s, "SELECT count(*) FROM conversa_leitura")).as("apagar a conversa leva a marca").isEqualTo("2");
		executar(s, "DELETE FROM painel_usuario WHERE id = 101");
		assertThat(um(s, "SELECT count(*) FROM conversa_leitura")).as("apagar o usuário leva as marcas dele").isEqualTo("1");
		assertThat(um(s, "SELECT usuario_id FROM conversa_leitura")).isEqualTo("102");
	}
}
