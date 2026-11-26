package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/** QA da F2b: argumentos e ambiente hostis contra as três funções de resolução da V6 e o {@link ResolvedorDoCliente}. */
class ResolvedorHostilQaTest {

	private static final ZoneId UTC = ZoneId.of("UTC");
	private static Banco banco;
	private static HikariDataSource pool;
	private static ResolvedorDoCliente resolvedor;

	@BeforeAll
	static void semear() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		banco.semearComoDono(2, SementeDeTodasAsTabelas.doCliente(2));
		pool = banco.poolSemClienteDaApp(UTC);
		resolvedor = new ResolvedorDoCliente(JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC))),
				new ClienteDaInstalacao(new MockEnvironment()));
	}

	@AfterAll
	static void fechar() {
		pool.close();
	}

	private static String escalar(Statement s, String sql) throws SQLException {
		try (var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

	@Test
	void caf2_21_qa_argumentos_hostis_nas_funcoes_devolvem_nulo_ou_erro_limpo_nunca_outra_coluna() throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			assertThat(escalar(s, "SELECT cliente_do_login(NULL)")).isNull();
			assertThat(escalar(s, "SELECT cliente_do_usuario(NULL)")).isNull();
			assertThat(escalar(s, "SELECT cliente_da_instancia(NULL)")).isNull();
			assertThat(escalar(s, "SELECT cliente_do_login(repeat('x', 5000000))")).isNull();
			assertThat(escalar(s, "SELECT cliente_da_instancia(repeat('é', 1000000))")).isNull();
			assertThat(escalar(s, "SELECT cliente_do_login('login-1-0'' OR ''1''=''1')")).isNull();
			assertThat(escalar(s, "SELECT cliente_do_login('%')")).as("LIKE não vale").isNull();
			assertThat(escalar(s, "SELECT cliente_do_login('login-1-0' || chr(160))")).isNull();
			assertThat(escalar(s, "SELECT cliente_do_usuario(9223372036854775807)")).isNull();
			assertThat(escalar(s, "SELECT cliente_do_usuario(-9223372036854775808)")).isNull();
			assertThat(escalar(s, "SELECT cliente_do_login('login-2-0')")).isEqualTo("2");
			// texto onde se espera número: erro de tipo, sem valor devolvido
			try {
				s.executeQuery("SELECT cliente_do_usuario('101 OR 1=1')");
				org.junit.jupiter.api.Assertions.fail("devia recusar o texto");
			}
			catch (SQLException esperado) {
				assertThat(esperado.getSQLState()).isEqualTo("22P02");
			}
			// o resultado é uma só coluna, só números: nenhuma forma de pedir outra coluna da tabela
			try {
				s.executeQuery("SELECT (cliente_do_login('login-1-0')).login");
				org.junit.jupiter.api.Assertions.fail("bigint não tem campos");
			}
			catch (SQLException esperado) {
				assertThat(esperado.getSQLState()).isNotNull();
			}
		}
	}

	@Test
	void caf2_21_qa_search_path_e_tabela_temporaria_do_chamador_nao_enganam_a_funcao() throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TEMP TABLE painel_usuario (id bigint, login text, tenant_id bigint)");
			s.execute("INSERT INTO pg_temp.painel_usuario VALUES (101, 'login-1-0', 99), (555, 'falso', 77)");
			s.execute("CREATE TEMP TABLE numero (instancia text, tenant_id bigint)");
			s.execute("INSERT INTO pg_temp.numero VALUES ('inst-1-0', 99)");
			s.execute("SET search_path = pg_temp, public");
			assertThat(escalar(s, "SELECT cliente_do_login('login-1-0')")).isEqualTo("1");
			assertThat(escalar(s, "SELECT cliente_do_usuario(101)")).isEqualTo("1");
			assertThat(escalar(s, "SELECT cliente_do_login('falso')")).as("login que só existe na temporária").isNull();
			assertThat(escalar(s, "SELECT cliente_da_instancia('inst-1-0')")).isEqualTo("1");
			// operador/função do chamador no schema temporário também não entra
			s.execute("CREATE FUNCTION pg_temp.lower(text) RETURNS text LANGUAGE sql AS $$ SELECT 'x'::text $$");
			assertThat(escalar(s, "SELECT cliente_do_login('login-2-0')")).isEqualTo("2");
		}
	}

	@Test
	void caf2_21_qa_a_aplicacao_com_outro_cliente_ligado_ou_papel_alterado_nao_muda_a_resposta() throws SQLException {
		try (Connection c = banco.comoAppDoCliente(2).getConnection(); Statement s = c.createStatement()) {
			assertThat(escalar(s, "SELECT cliente_do_login('login-1-0')")).as("função global: o cliente da conexão não a limita nem a engana").isEqualTo("1");
			assertThat(escalar(s, "SELECT cliente_do_login('login-2-0')")).isEqualTo("2");
			assertThat(escalar(s, "SELECT count(*) FROM painel_usuario WHERE login = 'login-1-0'")).as("a tabela segue fechada para B").isEqualTo("0");
			for (String comando : new String[]{"SET ROLE postgres", "RESET ROLE; SET ROLE assistente_resolvedor",
					"ALTER FUNCTION cliente_da_instancia(text) SET search_path = public",
					"DROP FUNCTION cliente_do_login(text)"}) {
				try {
					s.execute(comando);
					org.junit.jupiter.api.Assertions.fail("aceito: " + comando);
				}
				catch (SQLException esperado) {
					assertThat(esperado.getSQLState()).as(comando).isIn("42501", "0LP01", "42704", "22023");
				}
			}
		}
	}

	@Test
	void caf2_21_qa_quem_nao_e_a_aplicacao_nao_executa_as_funcoes() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("DROP ROLE IF EXISTS qa_estranho");
			s.execute("CREATE ROLE qa_estranho NOLOGIN");
			try {
				s.execute("SET ROLE qa_estranho");
				for (String f : new String[]{"cliente_do_login('x')", "cliente_do_usuario(1)", "cliente_da_instancia('x')"}) {
					try {
						s.executeQuery("SELECT " + f);
						org.junit.jupiter.api.Assertions.fail("PUBLIC executou " + f);
					}
					catch (SQLException esperado) {
						assertThat(esperado.getSQLState()).as(f).isEqualTo("42501");
					}
				}
			}
			finally {
				s.execute("RESET ROLE");
				s.execute("DROP ROLE qa_estranho");
			}
		}
	}

	@Test
	void caf2_21_qa_nomes_globais_o_mesmo_login_ou_instancia_nao_existe_em_dois_clientes() throws SQLException {
		var dupLogin = "INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (9001, 'login-1-0', 'D', 'x', false, now(), now())";
		var dupInst = "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (9001, 'inst-1-0', 'D', false, true, 'desconhecido', now())";
		for (String sql : new String[]{dupLogin, dupInst}) {
			try {
				banco.semearComoDono(2, sql);
				org.junit.jupiter.api.Assertions.fail("o cliente 2 conseguiu repetir o nome do cliente 1: a resolução ficaria ambígua");
			}
			catch (IllegalStateException esperado) {
				assertThat(String.valueOf(esperado.getCause())).contains("duplicate key");
			}
		}
	}

	@Test
	void caf2_21_qa_o_resolvedor_java_aguenta_unicode_enorme_e_limites_sem_lancar() {
		assertThat(resolvedor.doUsuario(Long.MAX_VALUE)).isEmpty();
		assertThat(resolvedor.doUsuario(Long.MIN_VALUE)).isEmpty();
		assertThat(resolvedor.doLogin("🙂\u0301\u202e")).isEmpty();
		assertThat(resolvedor.doLogin("x".repeat(2_000_000))).isEmpty();
		assertThat(resolvedor.doLogin("   ")).isEmpty();
		assertThat(resolvedor.daInstancia("\n")).isEmpty();
		assertThat(resolvedor.daInstancia("inst-2-0 ")).isEmpty();
		assertThat(resolvedor.daInstancia("inst-2-0\u200b")).isEmpty();
		assertThat(resolvedor.doLogin("login-2-0").map(ResolvedorDoCliente.ClienteResolvido::id)).contains(new IdDoCliente(2));
	}
}
