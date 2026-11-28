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
 * Spec C, C3, D9, D10 e D22 no banco (V22): o formulário de ativação é do cliente (RLS e uma linha por cliente; a aplicação o apaga só no expurgo dos recusados, enquanto o {@code aceite} segue
 * sem {@code UPDATE} nem {@code DELETE}); as funções {@code equipe.aprovar_cliente} e {@code equipe.recusar_cliente} só fazem algo na camada da equipe e só sobre cliente pendente (aprovar cria a
 * conta de cobrança na mesma transação; recusar guarda o motivo só na ativação); {@code equipe.aprovados_desde} só devolve a contagem e vale em qualquer conexão da aplicação; as funções são
 * do papel do resolvedor, com {@code search_path} fixo e sem EXECUTE para PUBLIC.
 */
class FuncoesDaAtivacaoNoBancoTest {

	private static final String GRADE = "{\"numeros\":\"editar\"}";

	/** Semeia um cliente pendente com usuário e ativação como a verificação do cadastro deixaria. */
	private static long pendente(Banco banco, int id) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			// o membro 1 da equipe (quem aprova)
			s.execute("INSERT INTO equipe.membro (id, login, nome, senha_hash, papel, criado_em, atualizado_em) OVERRIDING SYSTEM VALUE "
					+ "VALUES (1, 'dono', 'Dono', 'x', 'dono', now(), now()) ON CONFLICT DO NOTHING");
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (" + id + ", 'C" + id + "', 'pendente')");
			s.execute(
					"INSERT INTO painel_usuario (id, tenant_id, login, nome, senha_hash, criado_em, atualizado_em) VALUES (" + id + id + ", " + id + ", 'c" + id
							+ "@exemplo.test', 'C', 'x', now(), now())");
			s.execute("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) VALUES (" + id + ", " + id + id
					+ ", 'estetica', 'autocadastro', now())");
		}
		return id;
	}

	private static Boolean aprovar(DataSource fonte, long cliente) throws SQLException {
		try (Connection c = fonte.getConnection(); var ps = c
				.prepareStatement("SELECT equipe.aprovar_cliente(?, 1, 'equipe:dono', now()::text, ?::jsonb, 'Razão', '11222333000181', 'c@exemplo.test')")) {
			ps.setLong(1, cliente);
			ps.setString(2, GRADE);
			try (var rs = ps.executeQuery()) {
				rs.next();
				boolean valor = rs.getBoolean(1);
				return rs.wasNull() ? null : valor;
			}
		}
	}

	private static Boolean recusar(DataSource fonte, long cliente) throws SQLException {
		try (Connection c = fonte.getConnection();
				var ps = c.prepareStatement("SELECT equipe.recusar_cliente(?, 'equipe:dono', now()::text, 'motivo interno')")) {
			ps.setLong(1, cliente);
			try (var rs = ps.executeQuery()) {
				rs.next();
				boolean valor = rs.getBoolean(1);
				return rs.wasNull() ? null : valor;
			}
		}
	}

	private static String escalar(Banco banco, String sql) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

	@Test
	void aprovar_na_camada_libera_e_cria_a_conta_na_mesma_transacao_e_so_uma_vez() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		long id = pendente(banco, 2);
		assertThat(aprovar(banco.comoAppNaCamada(), id)).isTrue();
		assertThat(escalar(banco, "SELECT situacao FROM cliente WHERE id = 2")).isEqualTo("ativo");
		assertThat(escalar(banco, "SELECT razao_social || '/' || documento || '/' || email_cobranca FROM equipe.conta WHERE cliente_id = 2"))
				.isEqualTo("Razão/11222333000181/c@exemplo.test");
		assertThat(escalar(banco, "SELECT count(*) FROM painel_permissao WHERE tenant_id = 2")).isEqualTo("1");
		assertThat(escalar(banco, "SELECT aprovado_por || '/' || (aprovado_em IS NOT NULL) FROM equipe.ativacao WHERE cliente_id = 2")).isEqualTo("1/true");
		// de novo: falso, nada muda; recusar depois também
		assertThat(aprovar(banco.comoAppNaCamada(), id)).isFalse();
		assertThat(recusar(banco.comoAppNaCamada(), id)).isFalse();
		assertThat(escalar(banco, "SELECT situacao FROM cliente WHERE id = 2")).isEqualTo("ativo");
		assertThat(escalar(banco, "SELECT count(*) FROM equipe.conta WHERE cliente_id = 2")).isEqualTo("1");
		// sem ativação ou sem cliente: falso
		assertThat(aprovar(banco.comoAppNaCamada(), 999)).isFalse();
	}

	@Test
	void recusar_na_camada_encerra_guarda_o_motivo_so_na_ativacao_e_nao_cria_conta() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		long id = pendente(banco, 3);
		assertThat(recusar(banco.comoAppNaCamada(), id)).isTrue();
		assertThat(escalar(banco, "SELECT situacao FROM cliente WHERE id = 3")).isEqualTo("encerrado");
		assertThat(escalar(banco, "SELECT motivo_recusa FROM equipe.ativacao WHERE cliente_id = 3")).isEqualTo("motivo interno");
		assertThat(escalar(banco, "SELECT count(*) FROM equipe.conta WHERE cliente_id = 3")).isEqualTo("0");
		assertThat(escalar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 3 AND alvo::text LIKE '%motivo%'")).isEqualTo("0");
		assertThat(escalar(banco, "SELECT count(*) FROM painel_auditoria WHERE tenant_id = 3 AND login = 'equipe:dono'")).isEqualTo("1");
		// de novo, e aprovar depois: falso
		assertThat(recusar(banco.comoAppNaCamada(), id)).isFalse();
		assertThat(aprovar(banco.comoAppNaCamada(), id)).isFalse();
		assertThat(escalar(banco, "SELECT situacao FROM cliente WHERE id = 3")).isEqualTo("encerrado");
		assertThat(escalar(banco, "SELECT count(*) FROM painel_permissao WHERE tenant_id = 3")).isEqualTo("0");
	}

	@Test
	void fora_da_camada_as_funcoes_devolvem_falso_e_nada_muda() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		long id = pendente(banco, 4);
		for (var fonte : new DataSource[]{banco.comoAppDoCliente(1), banco.comoAppDoCliente(4), banco.comoAppSemCliente(), banco.comoAppComCamadaCrua("EQUIPE"),
				banco.comoAppComCamadaCrua(""), banco.comoAppComValorCru("1")}) {
			assertThat(aprovar(fonte, id)).isFalse();
			assertThat(recusar(fonte, id)).isFalse();
		}
		assertThat(escalar(banco, "SELECT situacao FROM cliente WHERE id = 4")).isEqualTo("pendente");
		assertThat(escalar(banco, "SELECT count(*) FROM equipe.conta WHERE cliente_id = 4")).isEqualTo("0");
		assertThat(escalar(banco, "SELECT count(*) FROM equipe.ativacao WHERE cliente_id = 4 AND aprovado_em IS NULL AND recusado_em IS NULL")).isEqualTo("1");
	}

	@Test
	void aprovados_desde_so_conta_e_responde_em_qualquer_conexao_da_aplicacao() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		long a = pendente(banco, 5);
		pendente(banco, 6);
		assertThat(aprovar(banco.comoAppNaCamada(), a)).isTrue();
		for (var fonte : new DataSource[]{banco.comoAppNaCamada(), banco.comoAppDoCliente(1), banco.comoAppDoCliente(6), banco.comoAppSemCliente()}) {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement();
					var rs = s.executeQuery("SELECT equipe.aprovados_desde(now() - interval '7 days')")) {
				rs.next();
				assertThat(rs.getInt(1)).isEqualTo(1);
			}
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement();
					var rs = s.executeQuery("SELECT equipe.aprovados_desde(now() + interval '1 day')")) {
				rs.next();
				assertThat(rs.getInt(1)).isZero();
			}
		}
		// as clientes criadas pela equipe (origem equipe) não entram no ritmo do autocadastro
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (9, 'C9', 'ativo')");
			s.execute(
					"INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em) VALUES (9, 1, 'estetica', 'equipe', now(), now())");
		}
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT equipe.aprovados_desde(now() - interval '7 days')")) {
			rs.next();
			assertThat(rs.getInt(1)).isEqualTo(1);
		}
	}

	@Test
	void o_formulario_e_do_cliente_com_rls_e_a_aplicacao_nao_o_cria_para_outro() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		String insere = "INSERT INTO formulario_de_ativacao (respostas, criado_em, atualizado_em) VALUES ('{\"cidade\":\"A\"}', now(), now())";
		try (Connection a = banco.comoAppDoCliente(1).getConnection(); Statement sa = a.createStatement();
				Connection b = banco.comoAppDoCliente(2).getConnection();
				Statement sb = b.createStatement()) {
			sa.execute(insere);
			// uma linha por cliente
			assertThatThrownBy(() -> sa.execute(insere)).isInstanceOf(SQLException.class).hasMessageContaining("formulario_de_ativacao_pkey");
			sb.execute(insere.replace("\"A\"", "\"B\""));
			assertThat(contar(sa, "SELECT count(*) FROM formulario_de_ativacao")).isEqualTo(1);
			assertThat(contar(sb, "SELECT count(*) FROM formulario_de_ativacao WHERE respostas ->> 'cidade' = 'B'")).isEqualTo(1);
			assertThat(contar(sa, "SELECT count(*) FROM formulario_de_ativacao WHERE respostas ->> 'cidade' = 'B'")).isZero();
			// o cliente 1 não grava com o tenant_id de outro nem muda a linha dele
			assertThatThrownBy(() -> sa.execute("INSERT INTO formulario_de_ativacao (tenant_id, criado_em, atualizado_em) VALUES (2, now(), now())"))
					.isInstanceOf(SQLException.class).hasMessageContaining("row-level security");
			assertThat(sa.executeUpdate("UPDATE formulario_de_ativacao SET respostas = '{}'::jsonb WHERE tenant_id = 2")).isZero();
			assertThat(sa.executeUpdate("DELETE FROM formulario_de_ativacao WHERE tenant_id = 2")).isZero();
		}
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			assertThat(contar(s, "SELECT count(*) FROM formulario_de_ativacao")).isZero();
			assertThatThrownBy(() -> s.execute(insere)).isInstanceOf(SQLException.class);
		}
		// o aceite segue sem UPDATE nem DELETE (a prova do contrato fica 5 anos)
		try (Connection c = banco.comoAppDoCliente(1).getConnection(); Statement s = c.createStatement()) {
			for (String comando : new String[]{"UPDATE aceite SET versao = '2'", "DELETE FROM aceite"}) {
				assertThatThrownBy(() -> s.execute(comando)).as(comando).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
			}
		}
	}

	private static Boolean anonimizar(DataSource fonte, long cliente) throws SQLException {
		try (Connection c = fonte.getConnection(); var ps = c.prepareStatement("SELECT equipe.anonimizar_cliente_recusado(?)")) {
			ps.setLong(1, cliente);
			try (var rs = ps.executeQuery()) {
				rs.next();
				return rs.getBoolean(1);
			}
		}
	}

	@Test
	void anonimizar_so_vale_na_camada_e_so_para_cliente_encerrado_com_recusa() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		long recusado = pendente(banco, 7);
		long aprovado = pendente(banco, 8);
		long pendenteAinda = pendente(banco, 9);
		assertThat(recusar(banco.comoAppNaCamada(), recusado)).isTrue();
		assertThat(aprovar(banco.comoAppNaCamada(), aprovado)).isTrue();
		// encerrado sem recusa na ativação (SQL do dono): também não
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (10, 'Dez', 'encerrado')");
			s.execute(
					"INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) VALUES (10, 1, 'estetica', 'autocadastro', now())");
		}
		for (var fonte : new DataSource[]{banco.comoAppDoCliente(1), banco.comoAppDoCliente(7), banco.comoAppSemCliente(),
				banco.comoAppComCamadaCrua("EQUIPE")}) {
			assertThat(anonimizar(fonte, recusado)).isFalse();
		}
		assertThat(escalar(banco, "SELECT nome FROM cliente WHERE id = 7")).isEqualTo("C7");
		for (long outro : new long[]{aprovado, pendenteAinda, 10, 999}) {
			assertThat(anonimizar(banco.comoAppNaCamada(), outro)).as("cliente " + outro).isFalse();
		}
		assertThat(escalar(banco, "SELECT nome FROM cliente WHERE id = 8")).isEqualTo("C8");
		assertThat(anonimizar(banco.comoAppNaCamada(), recusado)).isTrue();
		assertThat(escalar(banco, "SELECT nome FROM cliente WHERE id = 7")).isEqualTo("cliente encerrado #7");
	}

	@Test
	void as_funcoes_sao_do_resolvedor_com_search_path_fixo_e_so_a_aplicacao_executa() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT p.proname, r.rolname, p.prosecdef, p.proconfig::text, has_function_privilege('public', p.oid, 'EXECUTE'), "
						+ "has_function_privilege('" + PostgresDeTeste.APP + "', p.oid, 'EXECUTE') FROM pg_proc p JOIN pg_roles r ON r.oid = p.proowner "
						+ "WHERE p.pronamespace = 'equipe'::regnamespace AND p.proname IN ('aprovar_cliente', 'recusar_cliente', 'aprovados_desde', 'anonimizar_cliente_recusado') ORDER BY p.proname")) {
			int vistas = 0;
			while (rs.next()) {
				vistas++;
				assertThat(rs.getString(2)).isEqualTo("assistente_resolvedor");
				assertThat(rs.getBoolean(3)).isTrue();
				assertThat(rs.getString(4)).contains("search_path=pg_catalog, pg_temp");
				assertThat(rs.getBoolean(5)).as(rs.getString(1) + ": EXECUTE para PUBLIC").isFalse();
				assertThat(rs.getBoolean(6)).isTrue();
			}
			assertThat(vistas).isEqualTo(4);
		}
	}

	private static long contar(Statement s, String sql) throws SQLException {
		try (var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
	}
}
