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
 * Spec C, C1, D22, CAC.3 e CAC.5 no banco: as duas funções que criam o cliente e mudam a situação dele só fazem algo de dentro da camada da equipe (no cliente, no
 * global e com a chave em outro valor devolvem {@code NULL}/{@code false} e nada muda); só a transição {@code pendente -> ativo|encerrado}; a aplicação continua sem
 * {@code INSERT}/{@code UPDATE} direto em {@code cliente}; a função é do papel do resolvedor, com {@code search_path} fixo e sem EXECUTE para PUBLIC. O {@code aceite}
 * só aceita {@code SELECT}/{@code INSERT} da aplicação e cada cliente vê só os seus; a {@code equipe.ativacao} só responde na camada.
 */
class FuncoesDoClienteNoBancoTest {

	private static Long criar(DataSource fonte) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery("SELECT equipe.criar_cliente('Novo')")) {
			rs.next();
			long valor = rs.getLong(1);
			return rs.wasNull() ? null : valor;
		}
	}

	private static Boolean mudar(DataSource fonte, Long id, String de, String para) throws SQLException {
		try (Connection c = fonte.getConnection(); var ps = c.prepareStatement("SELECT equipe.mudar_situacao_do_cliente(?, ?, ?)")) {
			ps.setObject(1, id);
			ps.setString(2, de);
			ps.setString(3, para);
			try (var rs = ps.executeQuery()) {
				rs.next();
				boolean valor = rs.getBoolean(1);
				return rs.wasNull() ? null : valor;
			}
		}
	}

	private static String situacao(Banco banco, long id) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT situacao FROM cliente WHERE id = " + id)) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

	private static long totalDeClientes(Banco banco) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM cliente")) {
			rs.next();
			return rs.getLong(1);
		}
	}

	@Test
	void na_camada_cria_o_cliente_pendente_e_so_pendente_vira_ativo_ou_encerrado() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		long antes = totalDeClientes(banco);
		Long id = criar(banco.comoAppNaCamada());
		assertThat(id).isNotNull().isGreaterThan(1);
		assertThat(totalDeClientes(banco)).isEqualTo(antes + 1);
		assertThat(situacao(banco, id)).isEqualTo("pendente");
		// transições fora do combinado
		assertThat(mudar(banco.comoAppNaCamada(), id, "ativo", "encerrado")).isFalse();
		assertThat(mudar(banco.comoAppNaCamada(), id, "pendente", "suspenso")).isFalse();
		assertThat(mudar(banco.comoAppNaCamada(), id, "pendente", "pendente")).isFalse();
		assertThat(mudar(banco.comoAppNaCamada(), id, "pendente", null)).isFalse();
		assertThat(mudar(banco.comoAppNaCamada(), id, null, "ativo")).isFalse();
		assertThat(mudar(banco.comoAppNaCamada(), 999999L, "pendente", "ativo")).isFalse();
		assertThat(situacao(banco, id)).isEqualTo("pendente");
		// pendente -> ativo; de novo não (já não está pendente) e ativo não volta
		assertThat(mudar(banco.comoAppNaCamada(), id, "pendente", "ativo")).isTrue();
		assertThat(situacao(banco, id)).isEqualTo("ativo");
		assertThat(mudar(banco.comoAppNaCamada(), id, "pendente", "ativo")).isFalse();
		assertThat(mudar(banco.comoAppNaCamada(), id, "pendente", "encerrado")).isFalse();
		assertThat(situacao(banco, id)).isEqualTo("ativo");
		// pendente -> encerrado
		long outro = criar(banco.comoAppNaCamada());
		assertThat(mudar(banco.comoAppNaCamada(), outro, "pendente", "encerrado")).isTrue();
		assertThat(situacao(banco, outro)).isEqualTo("encerrado");
		// o cliente da instalação não é tocado
		assertThat(mudar(banco.comoAppNaCamada(), 1L, "pendente", "encerrado")).isFalse();
		assertThat(situacao(banco, 1)).isEqualTo("ativo");
	}

	@Test
	void fora_da_camada_as_funcoes_devolvem_nulo_ou_falso_e_nada_muda() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		long pendente = criar(banco.comoAppNaCamada());
		long antes = totalDeClientes(banco);
		for (var fonte : new DataSource[]{banco.comoAppDoCliente(1), banco.comoAppSemCliente(), banco.comoAppComCamadaCrua("EQUIPE"),
				banco.comoAppComCamadaCrua(" equipe"), banco.comoAppComCamadaCrua("equipe "), banco.comoAppComCamadaCrua(""), banco.comoAppComValorCru("1")}) {
			assertThat(criar(fonte)).isNull();
			assertThat(mudar(fonte, pendente, "pendente", "ativo")).isFalse();
			assertThat(mudar(fonte, pendente, "pendente", "encerrado")).isFalse();
		}
		assertThat(totalDeClientes(banco)).isEqualTo(antes);
		assertThat(situacao(banco, pendente)).isEqualTo("pendente");
	}

	@Test
	void a_aplicacao_continua_sem_insert_nem_update_direto_em_cliente() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		for (var fonte : new DataSource[]{banco.comoAppNaCamada(), banco.comoAppDoCliente(1), banco.comoAppSemCliente()}) {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
				assertThatThrownBy(() -> s.execute("INSERT INTO cliente (nome) VALUES ('direto')")).isInstanceOf(SQLException.class)
						.hasMessageContaining("permission denied");
				assertThatThrownBy(() -> s.execute("UPDATE cliente SET situacao = 'encerrado' WHERE id = 1")).isInstanceOf(SQLException.class)
						.hasMessageContaining("permission denied");
				assertThatThrownBy(() -> s.execute("DELETE FROM cliente WHERE id = 1")).isInstanceOf(SQLException.class)
						.hasMessageContaining("permission denied");
			}
		}
		assertThat(situacao(banco, 1)).isEqualTo("ativo");
	}

	@Test
	void as_funcoes_sao_do_resolvedor_com_search_path_fixo_e_so_a_aplicacao_executa() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT p.proname, r.rolname, p.prosecdef, p.proconfig::text, has_function_privilege('public', p.oid, 'EXECUTE'), "
						+ "has_function_privilege('" + PostgresDeTeste.APP + "', p.oid, 'EXECUTE') FROM pg_proc p JOIN pg_roles r ON r.oid = p.proowner "
						+ "WHERE p.pronamespace = 'equipe'::regnamespace AND p.proname IN ('criar_cliente', 'mudar_situacao_do_cliente') ORDER BY p.proname")) {
			int vistas = 0;
			while (rs.next()) {
				vistas++;
				assertThat(rs.getString(1)).isNotNull();
				assertThat(rs.getString(2)).isEqualTo("assistente_resolvedor");
				assertThat(rs.getBoolean(3)).isTrue();
				assertThat(rs.getString(4)).contains("search_path=pg_catalog, pg_temp");
				assertThat(rs.getBoolean(5)).as(rs.getString(1) + ": EXECUTE para PUBLIC").isFalse();
				assertThat(rs.getBoolean(6)).isTrue();
			}
			assertThat(vistas).isEqualTo(2);
		}
	}

	@Test
	void aceite_so_aceita_select_e_insert_da_aplicacao_e_cada_cliente_ve_so_os_seus() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		String insere = "INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termos-de-uso', '1', 'abc', now(), 'painel')";
		try (Connection a = banco.comoAppDoCliente(1).getConnection(); Statement sa = a.createStatement();
				Connection b = banco.comoAppDoCliente(2).getConnection();
				Statement sb = b.createStatement()) {
			sa.execute(insere);
			// o aceite é idempotente (spec C, A1): o mesmo documento na mesma versão não entra duas vezes para o mesmo cliente
			assertThatThrownBy(() -> sa.execute(insere)).isInstanceOf(SQLException.class).hasMessageContaining("ux_aceite_cliente_documento_versao");
			sb.execute(insere);
			assertThat(contar(sa, "SELECT count(*) FROM aceite")).isEqualTo(1);
			assertThat(contar(sb, "SELECT count(*) FROM aceite")).isEqualTo(1);
			for (String comando : new String[]{"UPDATE aceite SET versao = '2'", "DELETE FROM aceite", "TRUNCATE aceite"}) {
				assertThatThrownBy(() -> sa.execute(comando)).as(comando).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
			}
			// o aceite do cliente 1 não nasce com tenant_id de outro (o WITH CHECK da política)
			assertThatThrownBy(
					() -> sa.execute("INSERT INTO aceite (tenant_id, documento, versao, sha256, aceito_em, origem) VALUES (2, 'x', '1', 'a', now(), 'painel')"))
					.isInstanceOf(SQLException.class).hasMessageContaining("row-level security");
			// origem fora da lista
			assertThatThrownBy(() -> sa.execute("INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('x', '1', 'a', now(), 'telepatia')"))
					.isInstanceOf(SQLException.class).hasMessageContaining("aceite_origem_check");
		}
		// sem cliente na conexão, nada
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			assertThat(contar(s, "SELECT count(*) FROM aceite")).isZero();
			assertThatThrownBy(() -> s.execute(insere)).isInstanceOf(SQLException.class);
		}
	}

	@Test
	void a_ativacao_da_equipe_so_responde_na_camada() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		// a ativacao tem FK para cliente (como a equipe.conta da V12): os dois existem antes
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (7, 'Sete', 'ativo'), (8, 'Oito', 'ativo')");
		}
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) VALUES (7, 3, 'estetica', 'equipe', now())");
			assertThat(contar(s, "SELECT count(*) FROM equipe.ativacao")).isEqualTo(1);
		}
		for (var fonte : new DataSource[]{banco.comoAppDoCliente(1), banco.comoAppSemCliente(), banco.comoAppComCamadaCrua("EQUIPE")}) {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
				assertThat(contar(s, "SELECT count(*) FROM equipe.ativacao")).isZero();
				assertThatThrownBy(() -> s.execute("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em) "
						+ "VALUES (8, 3, 'estetica', 'equipe', now())")).isInstanceOf(SQLException.class);
			}
		}
	}

	private static long contar(Statement s, String sql) throws SQLException {
		try (var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
	}
}
