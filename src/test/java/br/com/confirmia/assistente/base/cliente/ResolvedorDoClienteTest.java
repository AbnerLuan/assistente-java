package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.cliente.ResolvedorDoCliente.ClienteResolvido;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * CAF2.21 e a resolução do cliente (spec F2, F2b, D9 e D10): as três funções da V6 devolvem só o id do cliente (ou nada), sem cliente na conexão; a
 * aplicação não vira o papel resolvedor nem lê outra coluna por elas; a chave do gateway e a Central resolvem para o cliente da instalação. Pool de
 * uma conexão como o de produção, sem passar pelo Spring.
 */
class ResolvedorDoClienteTest {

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
		var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC)));
		resolvedor = new ResolvedorDoCliente(jdbc, new ClienteDaInstalacao(new MockEnvironment()));
	}

	@AfterAll
	static void fechar() {
		pool.close();
	}

	@Test
	void caf2_21_o_usuario_o_login_e_a_instancia_resolvem_para_o_cliente_dono_sem_cliente_na_conexao() {
		assertThat(ContextoDoCliente.atual()).as("nenhum cliente ligado: é o que acontece antes de haver cliente").isEmpty();
		assertThat(resolvedor.doUsuario(101).map(ClienteResolvido::id)).contains(new IdDoCliente(1));
		assertThat(resolvedor.doUsuario(201).map(ClienteResolvido::id)).contains(new IdDoCliente(2));
		assertThat(resolvedor.doLogin("login-1-0").map(ClienteResolvido::id)).contains(new IdDoCliente(1));
		assertThat(resolvedor.doLogin("login-2-0").map(ClienteResolvido::id)).contains(new IdDoCliente(2));
		assertThat(resolvedor.daInstancia("inst-1-0").map(ClienteResolvido::id)).contains(new IdDoCliente(1));
		assertThat(resolvedor.daInstancia("inst-2-0").map(ClienteResolvido::id)).contains(new IdDoCliente(2));
		assertThat(ContextoDoCliente.atual()).as("e nada ficou ligado depois").isEmpty();
	}

	@Test
	void caf2_21_desconhecido_nulo_ou_quase_igual_nao_resolve_e_nunca_lanca() {
		assertThat(resolvedor.doUsuario(999)).isEmpty();
		assertThat(resolvedor.doUsuario(0)).isEmpty();
		assertThat(resolvedor.doUsuario(-1)).isEmpty();
		assertThat(resolvedor.doLogin("nao-existe")).isEmpty();
		assertThat(resolvedor.doLogin("LOGIN-1-0")).as("caixa diferente: o login guardado é o normalizado").isEmpty();
		assertThat(resolvedor.doLogin(" login-1-0")).isEmpty();
		assertThat(resolvedor.doLogin("")).isEmpty();
		assertThat(resolvedor.doLogin(null)).isEmpty();
		assertThat(resolvedor.doLogin("login-1-0\0")).as("NUL: o PostgreSQL recusa o texto; aqui é só 'não existe'").isEmpty();
		assertThat(resolvedor.daInstancia("inst-1-0/")).as("barra final").isEmpty();
		assertThat(resolvedor.daInstancia("INST-1-0")).isEmpty();
		assertThat(resolvedor.daInstancia("inst-1-0' OR '1'='1")).isEmpty();
		assertThat(resolvedor.daInstancia(null)).isEmpty();
		assertThat(resolvedor.daInstancia("a\0b")).isEmpty();
		assertThat(resolvedor.daInstancia("x".repeat(5000))).isEmpty();
	}

	@Test
	void caf2_21_a_aplicacao_chama_as_funcoes_e_so_recebe_uma_coluna_com_o_id() throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			var rs = s.executeQuery("SELECT * FROM cliente_do_login('login-2-0')");
			assertThat(rs.getMetaData().getColumnCount()).isEqualTo(1);
			assertThat(rs.getMetaData().getColumnTypeName(1)).isEqualTo("int8");
			assertThat(rs.next()).isTrue();
			assertThat(rs.getLong(1)).isEqualTo(2);
			// o RLS segue fechando as tabelas para a mesma conexão: sem cliente, nenhuma linha de painel_usuario
			var tabela = s.executeQuery("SELECT count(*) FROM painel_usuario");
			tabela.next();
			assertThat(tabela.getLong(1)).isZero();
		}
	}

	@Test
	void caf2_21_a_aplicacao_nao_vira_o_papel_resolvedor_nem_le_outra_coluna() throws SQLException {
		for (String comando : List.of("SET ROLE " + SchemaDoPostgres.PAPEL_RESOLVEDOR, "SET SESSION AUTHORIZATION " + SchemaDoPostgres.PAPEL_RESOLVEDOR,
				"GRANT " + SchemaDoPostgres.PAPEL_RESOLVEDOR + " TO " + PostgresDeTeste.APP,
				"ALTER FUNCTION cliente_do_login(text) OWNER TO " + PostgresDeTeste.APP,
				"CREATE OR REPLACE FUNCTION cliente_do_login(p_login text) RETURNS bigint LANGUAGE sql AS $$ SELECT 1::bigint $$",
				"CREATE FUNCTION public.roubar() RETURNS text LANGUAGE sql SECURITY DEFINER AS $$ SELECT senha_hash FROM painel_usuario LIMIT 1 $$")) {
			assertThat(recusa(comando)).as(comando).isIn("42501", "0LP01");
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			// o papel resolvedor só alcança as colunas das funções
			var colunas = new ArrayList<String>();
			var rs = s.executeQuery("SELECT table_name || '.' || column_name FROM information_schema.column_privileges WHERE grantee = '"
					+ SchemaDoPostgres.PAPEL_RESOLVEDOR + "' AND privilege_type = 'SELECT' AND table_schema = 'public' ORDER BY 1");
			while (rs.next()) {
				colunas.add(rs.getString(1));
			}
			assertThat(colunas).containsExactly("cliente.id", "cliente.nome", "cliente.situacao", "formulario_de_ativacao.respostas",
					"formulario_de_ativacao.tenant_id", "identidade_do_usuario.tenant_id",
					"identidade_do_usuario.tipo", "identidade_do_usuario.valor", "numero.instancia", "numero.meta_phone_number_id", "numero.tenant_id",
					"painel_auditoria.tenant_id", "painel_auditoria.usuario_id", "painel_usuario.ativo", "painel_usuario.id", "painel_usuario.login",
					"painel_usuario.nome", "painel_usuario.tenant_id", "painel_usuario.versao_sessao");
			// quem pode executar: a aplicação e o dono do papel; PUBLIC não
			var acl = s.executeQuery("SELECT string_agg(proname || '=' || coalesce(proacl::text, 'NULL'), ' | ' ORDER BY proname) FROM pg_proc "
					+ "WHERE proname IN ('cliente_do_login', 'cliente_do_usuario', 'cliente_da_instancia', 'clientes_do_percurso', 'instancias_do_webhook')");
			acl.next();
			assertThat(acl.getString(1)).doesNotContain("NULL").doesNotContainPattern("[{,]=X/")
					.contains(PostgresDeTeste.APP + "=X/" + SchemaDoPostgres.PAPEL_RESOLVEDOR);
		}
	}

	private static String recusa(String comando) {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute(comando);
			return "ACEITO";
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	@Test
	void caf2_21_o_papel_resolvedor_nao_faz_login_e_nao_e_superusuario() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			var rs = s.executeQuery("SELECT rolcanlogin, rolsuper, rolbypassrls FROM pg_roles WHERE rolname = '" + SchemaDoPostgres.PAPEL_RESOLVEDOR + "'");
			assertThat(rs.next()).isTrue();
			assertThat(rs.getBoolean(1)).as("login").isFalse();
			assertThat(rs.getBoolean(2)).as("superusuário").isFalse();
			assertThat(rs.getBoolean(3)).as("bypassrls: só ele atravessa o RLS forçado").isTrue();
		}
	}

	@Test
	void caf2_21_a_chave_do_gateway_da_instalacao_liga_o_cliente_da_instalacao_e_outra_nao() {
		assertThat(resolvedor.doTokenDoGateway("chave-sintetica", "chave-sintetica")).contains(new IdDoCliente(1));
		assertThat(resolvedor.doTokenDoGateway("outra", "chave-sintetica")).isEmpty();
		assertThat(resolvedor.doTokenDoGateway("chave-sinteticA", "chave-sintetica")).isEmpty();
		assertThat(resolvedor.doTokenDoGateway("chave-sintetica ", "chave-sintetica")).isEmpty();
		assertThat(resolvedor.doTokenDoGateway("", "")).as("chave vazia nunca vale, nem contra uma instalação sem chave").isEmpty();
		assertThat(resolvedor.doTokenDoGateway("x", "")).isEmpty();
		assertThat(resolvedor.doTokenDoGateway(null, "x")).isEmpty();
		assertThat(resolvedor.doTokenDoGateway("x", null)).isEmpty();
	}

	@Test
	void caf2_21_a_central_resolve_para_o_cliente_da_instalacao_configurada() {
		var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC)));
		var no2 = new ResolvedorDoCliente(jdbc, new ClienteDaInstalacao(new MockEnvironment().withProperty(ClienteDaInstalacao.CHAVE, "2")));
		assertThat(resolvedor.daCentral()).isEqualTo(new IdDoCliente(1));
		assertThat(no2.daCentral()).isEqualTo(new IdDoCliente(2));
		assertThat(no2.doTokenDoGateway("k", "k")).contains(new IdDoCliente(2));
	}

	@Test
	void caf2_21_dentro_de_um_cliente_ligado_a_resolucao_continua_global_e_nao_troca_o_cliente() {
		ContextoDoCliente.executar(new IdDoCliente(1), () -> {
			assertThat(resolvedor.doLogin("login-2-0").map(ClienteResolvido::id)).as("as funções não dependem do cliente da conexão")
					.contains(new IdDoCliente(2));
			assertThat(ContextoDoCliente.exigir()).isEqualTo(new IdDoCliente(1));
		});
		assertThatThrownBy(() -> ContextoDoCliente.executar(new IdDoCliente(1), () -> ContextoDoCliente.executar(new IdDoCliente(2), () -> {
		}))).isInstanceOf(IllegalStateException.class);
	}
}
