package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * A tabela {@code painel_do_cliente} (V20, spec P, D14) no banco: uma linha por cliente, RLS forçado com a política padrão, e a aplicação só lê, insere e atualiza (nunca apaga). Ela
 * fica fora do {@code IsolamentoNoBancoTest} (que apaga a linha de A para provar o isolamento) por ter essa regra própria, como o {@code aceite} e o limite.
 */
class PainelDoClienteNoBancoTest {

	private static final long A = 1;
	private static final long B = 2;
	private static Banco banco;

	@BeforeAll
	static void semear() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(A, "INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())");
		banco.semearComoDono(B, "INSERT INTO painel_do_cliente (primeiros_passos_dispensados_em) VALUES (now())");
	}

	private static String tentar(DataSource fonte, String comando) throws SQLException {
		try (Connection c = fonte.getConnection()) {
			c.setAutoCommit(false);
			try (Statement s = c.createStatement()) {
				return "afetou " + s.executeUpdate(comando);
			}
			catch (SQLException recusa) {
				return recusa.getSQLState();
			}
			finally {
				c.rollback();
			}
		}
	}

	private static long contar(DataSource fonte, String consulta) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	@Test
	void cada_cliente_ve_so_a_propria_linha() throws SQLException {
		assertThat(contar(banco.comoAppDoCliente(A), "SELECT count(*) FROM painel_do_cliente")).isEqualTo(1);
		assertThat(contar(banco.comoAppDoCliente(B), "SELECT count(*) FROM painel_do_cliente")).isEqualTo(1);
		assertThat(contar(banco.comoAppDoCliente(A), "SELECT count(*) FROM painel_do_cliente WHERE tenant_id = " + B)).isZero();
		assertThat(contar(banco.comoAppDoCliente(A), "SELECT count(*) FROM painel_do_cliente WHERE primeiros_passos_dispensados_em IS NOT NULL")).isZero();
		assertThat(contar(banco.comoSuperusuario(), "SELECT count(*) FROM painel_do_cliente")).isEqualTo(2);
		assertThat(contar(banco.comoAppSemCliente(), "SELECT count(*) FROM painel_do_cliente")).isZero();
		for (String valor : new String[]{"0", "-1", "99"}) {
			assertThat(contar(banco.comoAppComValorCru(valor), "SELECT count(*) FROM painel_do_cliente")).as(valor).isZero();
		}
	}

	@Test
	void a_aplicacao_atualiza_a_propria_e_nao_a_do_outro() throws SQLException {
		var comoA = banco.comoAppDoCliente(A);
		assertThat(tentar(comoA, "UPDATE painel_do_cliente SET atualizado_em = now()")).isEqualTo("afetou 1");
		assertThat(tentar(comoA, "UPDATE painel_do_cliente SET atualizado_em = now() WHERE tenant_id = " + B)).isEqualTo("afetou 0");
		// passar a linha para o outro cliente: recusado pela política (WITH CHECK) ou pela chave primária
		assertThat(tentar(comoA, "UPDATE painel_do_cliente SET tenant_id = " + B)).isIn("42501", "23505");
		assertThat(tentar(banco.comoAppSemCliente(), "UPDATE painel_do_cliente SET atualizado_em = now()")).isEqualTo("afetou 0");
	}

	@Test
	void a_aplicacao_nunca_apaga_nem_esvazia_a_tabela() throws SQLException {
		for (var fonte : new DataSource[]{banco.comoAppDoCliente(A), banco.comoAppDoCliente(B), banco.comoAppSemCliente()}) {
			assertThat(tentar(fonte, "DELETE FROM painel_do_cliente")).isEqualTo("42501");
			assertThat(tentar(fonte, "TRUNCATE painel_do_cliente")).isEqualTo("42501");
		}
		assertThat(contar(banco.comoSuperusuario(), "SELECT count(*) FROM painel_do_cliente")).isEqualTo(2);
	}

	@Test
	void insert_com_tenant_de_outro_cliente_ou_sem_cliente_e_recusado() throws SQLException {
		assertThat(tentar(banco.comoAppDoCliente(A), "INSERT INTO painel_do_cliente (tenant_id) VALUES (" + B + ")")).isIn("42501", "23505");
		assertThat(tentar(banco.comoAppSemCliente(), "INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())")).isIn("23502", "42501");
		// a linha do próprio cliente repetida bate na chave primária: uma linha por cliente
		assertThat(tentar(banco.comoAppDoCliente(A), "INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())")).isEqualTo("23505");
	}

	@Test
	void so_existe_cliente_que_existe_a_chave_aponta_para_cliente() throws SQLException {
		assertThat(tentar(banco.comoDonoDoCliente(77), "INSERT INTO painel_do_cliente (tenant_id) VALUES (77)")).isIn("23503", "42501");
	}

	@Test
	void rls_forcado_e_politica_padrao_na_tabela() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery(
						"SELECT relrowsecurity, relforcerowsecurity, (SELECT count(*) FROM pg_policies WHERE tablename = 'painel_do_cliente') FROM pg_class "
								+ "WHERE relname = 'painel_do_cliente' AND relnamespace = 'public'::regnamespace")) {
			rs.next();
			assertThat(rs.getBoolean(1)).isTrue();
			assertThat(rs.getBoolean(2)).isTrue();
			assertThat(rs.getLong(3)).isEqualTo(1);
		}
	}
}
