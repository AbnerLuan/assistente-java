package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec P, P4, D16 (a migração é a V24, reservada no lugar da V23): a V24 acrescenta {@code limite_do_cliente.usuarios} (anulável, não negativa) e dá {@code cliente_equipe} editar ao responsável
 * de cada cliente que não é o da instalação (quem tem {@code atendimento_exclusao} editar). Quem não é responsável e a instalação não mudam; o FORCE do RLS volta ligado. Um banco na V23 recebe
 * a V24 sem perder nada. O número de migrações aplicadas depende das fatias que ainda faltam entrar: quando elas entrarem, o total aqui sobe junto.
 */
class MigracaoDaV24Test {

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void executarNoCliente(DataSource dono, long cliente, String... comandos) {
		try (Connection c = dono.getConnection()) {
			c.setAutoCommit(false);
			try (var definir = c.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
				definir.setString(1, Long.toString(cliente));
				definir.execute();
			}
			try (Statement s = c.createStatement()) {
				for (String comando : comandos) {
					s.execute(comando);
				}
			}
			c.commit();
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void semear(DataSource dono, long cliente, long usuario, String login, String... funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + usuario + ", '" + login
				+ "', '" + login
				+ "', 'x', false, now(), now())");
		for (String funcao : funcoes) {
			String[] partes = funcao.split(":");
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + usuario + ", '" + partes[0] + "', '" + partes[1] + "')");
		}
		executarNoCliente(dono, cliente, comandos.toArray(String[]::new));
	}

	/** Um banco na V23 com a instalação (1) e dois clientes (2 e 3): cada um com um responsável e um usuário comum. */
	private static PostgresDeTeste.Banco bancoNaV23() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "23");
		for (long cliente : new long[]{2, 3}) {
			executarNoCliente(dono, cliente, "INSERT INTO cliente (id, nome) VALUES (" + cliente + ", 'Cliente Sintetico " + cliente + "')");
		}
		// a instalação: o dono do cliente 1 tem atendimento_exclusao e NÃO ganha a função
		semear(dono, 1, 10, "inst.responsavel", "numeros:editar", "atendimento_exclusao:editar");
		semear(dono, 2, 20, "b.responsavel", "numeros:editar", "atendimento_exclusao:editar", "cliente_config:editar");
		semear(dono, 2, 21, "b.recepcao", "atendimento_conversas:editar", "atendimento_exclusao:ver");
		semear(dono, 2, 22, "b.gestao", "numeros:editar", "cliente_config:editar");
		semear(dono, 3, 30, "c.responsavel", "atendimento_exclusao:editar");
		// um já com a função (a C1, depois da V24, a dá a quem nasce): a V24 não duplica nem rebaixa
		semear(dono, 3, 31, "c.outro", "atendimento_exclusao:editar", "cliente_equipe:ver");
		return banco;
	}

	@Test
	void d16_o_responsavel_de_cada_cliente_que_nao_e_a_instalacao_ganha_cliente_equipe_editar_e_so_ele() {
		var banco = bancoNaV23();
		var dono = banco.comoDonoSemCliente();
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP))
				.as("a V24, a V25, a V26, a V27, a V28, a V29 , a V30, a V31, a V32, a V33 (D) a V34 (I1), a V35 (G3), a V36 (I3) a V37 (M) , a V38 (I2c), a V39 (O5), a V40 (O6) e a V41 (O7) são as novas sobre a V23")
				.isEqualTo(UltimaMigracao.TOTAL - 23);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s,
				"SELECT string_agg(usuario_id::text || '@' || tenant_id::text || ':' || nivel, ',' ORDER BY usuario_id) FROM painel_permissao WHERE funcao = 'cliente_equipe'"))
				.isEqualTo("20@2:editar,30@3:editar,31@3:ver");
		// nada mais mudou: as outras permissões seguem como estavam
		assertThat(um(s, "SELECT count(*) FROM painel_permissao")).isEqualTo("15");
		assertThat(um(s, "SELECT string_agg(funcao || ':' || nivel, ',' ORDER BY funcao) FROM painel_permissao WHERE usuario_id = 10"))
				.as("a instalação não muda")
				.isEqualTo("atendimento_exclusao:editar,numeros:editar");
		assertThat(um(s, "SELECT string_agg(funcao || ':' || nivel, ',' ORDER BY funcao) FROM painel_permissao WHERE usuario_id = 21"))
				.isEqualTo("agenda:editar,atendimento_conversas:editar,atendimento_exclusao:ver");
		assertThat(um(s, "SELECT string_agg(funcao || ':' || nivel, ',' ORDER BY funcao) FROM painel_permissao WHERE usuario_id = 22"))
				.isEqualTo("cliente_config:editar,numeros:editar");
		assertThat(um(s, "SELECT count(*) FROM painel_usuario")).isEqualTo("6");
	}

	@Test
	void d16_a_coluna_usuarios_nasce_nula_para_todos_e_o_banco_recusa_negativo() {
		var banco = bancoNaV23();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		assertThat(um(s,
				"SELECT data_type || ':' || is_nullable FROM information_schema.columns WHERE table_name = 'limite_do_cliente' AND column_name = 'usuarios'"))
				.isEqualTo("integer:YES");
		assertThat(um(s, "SELECT count(*) FROM limite_do_cliente WHERE usuarios IS NOT NULL")).isEqualTo("0");
		assertThatThrownBy(() -> executarNoCliente(dono, 2, "INSERT INTO limite_do_cliente (usuarios) VALUES (-1)")).isInstanceOf(IllegalStateException.class);
		executarNoCliente(dono, 2, "INSERT INTO limite_do_cliente (usuarios) VALUES (5)");
		assertThat(um(s, "SELECT usuarios FROM limite_do_cliente WHERE tenant_id = 2")).isEqualTo("5");
	}

	@Test
	void d16_o_force_do_rls_volta_ligado_e_o_dono_sem_cliente_nao_passa_por_cima() throws SQLException {
		var banco = bancoNaV23();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		for (String tabela : new String[]{"painel_usuario", "painel_permissao", "limite_do_cliente"}) {
			assertThat(um(s,
					"SELECT relrowsecurity::text || '/' || relforcerowsecurity::text FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relname = '"
							+ tabela
							+ "'"))
					.as(tabela).isEqualTo("true/true");
		}
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement st = c.createStatement();
				var rs = st.executeQuery("SELECT count(*) FROM painel_permissao")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
	}

	@Test
	void d16_um_banco_vazio_recebe_a_v24_sem_erro_e_a_aplicacao_continua_so_com_select_em_limite_do_cliente() {
		var banco = PostgresDeTeste.vazio();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT count(*) FROM painel_permissao WHERE funcao = 'cliente_equipe'")).isEqualTo("0");
		assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'limite_do_cliente', 'SELECT')")).isEqualTo("t");
		assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'limite_do_cliente', 'INSERT')")).as("a aplicação só lê o limite")
				.isEqualTo("f");
	}
}
