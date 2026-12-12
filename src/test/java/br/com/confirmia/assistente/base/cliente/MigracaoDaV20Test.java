package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAP.16 (spec P, P2, D5/D13; a migração é a V20, reservada no lugar da V21): um banco na V19 com os clientes A, B e C fictícios, cada um com um responsável (o usuário de menor id) e
 * um usuário comum, recebe a V20. O responsável de cada cliente que não é o da instalação troca {@code atendimento_config} e {@code atendimento_sombra} por {@code cliente_config}
 * editar; o usuário comum e o cliente da instalação não mudam. A V20 tira o FORCE do RLS de {@code painel_usuario} e {@code painel_permissao} dentro da própria transação: o teste
 * confere que ele está ligado de novo no fim (e que a aplicação sem cliente continua sem ver linha nenhuma).
 */
class MigracaoDaV20Test {

	private static final long A = 2;
	private static final long B = 3;
	private static final long C = 4;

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

	/** usuario -> "funcao:nivel,funcao:nivel" ordenado, lido como superusuário (passa por todo RLS). */
	private static TreeMap<Long, String> permissoes(DataSource superusuario) {
		var mapa = new TreeMap<Long, String>();
		try (Connection c = superusuario.getConnection(); Statement s = c.createStatement();
				var rs = s
						.executeQuery("SELECT usuario_id, string_agg(funcao || ':' || nivel, ',' ORDER BY funcao) FROM painel_permissao GROUP BY usuario_id")) {
			while (rs.next()) {
				mapa.put(rs.getLong(1), rs.getString(2));
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
		return mapa;
	}

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** Um banco na V19 (o que a main tem) com os três clientes, cada um com o responsável (menor id) e um usuário comum. */
	private static PostgresDeTeste.Banco bancoNaV16ComOsClientes() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "19");
		for (long cliente : List.of(A, B, C)) {
			executarNoCliente(dono, cliente, "INSERT INTO cliente (id, nome) VALUES (" + cliente + ", 'Cliente Sintetico " + cliente + "')");
		}
		// o cliente 1 (a instalação): o primeiro usuário tem as duas funções técnicas e NÃO muda
		semear(dono, 1, 10, "inst.responsavel", "numeros:editar", "atendimento_config:editar", "atendimento_sombra:editar", "atendimento_exclusao:editar");
		semear(dono, 1, 11, "inst.comum", "atendimento_config:editar");
		// A: responsável com as duas; usuário comum com as duas em níveis diferentes
		semear(dono, A, 20, "a.responsavel", "numeros:editar", "atendimento_config:editar", "atendimento_sombra:editar", "atendimento_exclusao:editar",
				"atendimento_conversas:editar");
		semear(dono, A, 21, "a.comum", "atendimento_config:editar", "atendimento_sombra:ver", "atendimento_conversas:ver");
		// B: responsável só com a sombra; comum com a config
		semear(dono, B, 30, "b.responsavel", "atendimento_sombra:editar", "numeros:editar");
		semear(dono, B, 31, "b.comum", "atendimento_config:editar");
		// C: responsável sem nenhuma das duas (a equipe nunca as deu); comum com as duas
		semear(dono, C, 40, "c.responsavel", "numeros:editar", "atendimento_indicadores:ver");
		semear(dono, C, 41, "c.comum", "atendimento_config:editar", "atendimento_sombra:editar");
		return banco;
	}

	@Test
	void cap16_o_responsavel_de_cada_cliente_que_nao_e_a_instalacao_troca_as_duas_por_cliente_config_editar() {
		var banco = bancoNaV16ComOsClientes();
		var dono = banco.comoDonoSemCliente();
		var antes = permissoes(banco.comoSuperusuario());
		assertThat(antes).hasSize(8);

		int aplicadas = SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		assertThat(aplicadas)
				.as("a V20, a V21 (R1), a V22 (C3), a V23 (P3) a V24 (P4), a V25 (S4) , a V26 (R3), a V27 (J) e a V28 (auditoria) e a V29 (cobrança) e a V30 (tema) e a V31 (convite da equipe) e a V32 (nome da clínica) e a V33 (dados cadastrais) e a V34 (camadas da IA) e a V35 (G3, números ignorados) e a V36 (I3, agente do cliente) são novas sobre a V19")
				.isEqualTo(UltimaMigracao.TOTAL - 19);

		var depois = permissoes(banco.comoSuperusuario());
		// a instalação (cliente 1): nada muda, nem o responsável nem o comum
		assertThat(depois.get(10L)).isEqualTo(antes.get(10L)).contains("atendimento_config:editar").contains("atendimento_sombra:editar")
				.doesNotContain("cliente_config");
		assertThat(depois.get(11L)).isEqualTo(antes.get(11L));
		// A (a V24, depois, dá cliente_equipe editar a quem tem atendimento_exclusao editar: o responsável da conta)
		assertThat(depois.get(20L))
				.isEqualTo("agenda:editar,atendimento_conversas:editar,atendimento_exclusao:editar,cliente_config:editar,cliente_equipe:editar,numeros:editar");
		assertThat(depois.get(21L)).as("o comum não muda").isEqualTo(antes.get(21L));
		// B: só tinha a sombra e também passa a ter cliente_config editar
		assertThat(depois.get(30L)).isEqualTo("cliente_config:editar,numeros:editar");
		assertThat(depois.get(31L)).isEqualTo(antes.get(31L));
		// C: o responsável não tinha nenhuma das duas, então não ganha nada; o comum não muda
		assertThat(depois.get(40L)).isEqualTo(antes.get(40L)).doesNotContain("cliente_config");
		assertThat(depois.get(41L)).isEqualTo(antes.get(41L));
		// ninguém mais tem cliente_config
		assertThat(um(banco.comoSuperusuario(), "SELECT count(*) FROM painel_permissao WHERE funcao = 'cliente_config'")).isEqualTo("2");
		assertThat(um(banco.comoSuperusuario(), "SELECT count(*) FROM painel_permissao WHERE funcao = 'cliente_config' AND tenant_id = 1")).isEqualTo("0");
		assertThat(um(banco.comoSuperusuario(), "SELECT string_agg(DISTINCT nivel, ',') FROM painel_permissao WHERE funcao = 'cliente_config'"))
				.isEqualTo("editar");
	}

	@Test
	void cap16_a_troca_cai_no_cliente_certo_e_nao_cria_usuario_nem_apaga_permissao_de_outra_funcao() {
		var banco = bancoNaV16ComOsClientes();
		var superusuario = banco.comoSuperusuario();
		String usuariosAntes = um(superusuario, "SELECT count(*) FROM painel_usuario");
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		assertThat(um(superusuario, "SELECT count(*) FROM painel_usuario")).isEqualTo(usuariosAntes);
		assertThat(um(superusuario,
				"SELECT string_agg(usuario_id::text || '@' || tenant_id::text, ',' ORDER BY usuario_id) FROM painel_permissao WHERE funcao = 'cliente_config'"))
				.isEqualTo("20@" + A + ",30@" + B);
		// 20 permissões em 8 usuários antes; a V20 tira 3 (o 20 perde 2, o 30 perde 1) e acrescenta 2 (uma por responsável trocado): 19, e a V24 (P4) dá cliente_equipe editar ao único responsável com atendimento_exclusao fora da instalação (o 20): 20
		assertThat(um(superusuario, "SELECT count(*) FROM painel_permissao")).isEqualTo("21");
		assertThat(um(superusuario, "SELECT count(*) FROM painel_permissao WHERE funcao = 'numeros'")).isEqualTo("4");
	}

	@Test
	void cap16_o_force_do_rls_volta_ligado_em_painel_usuario_e_painel_permissao_e_em_toda_tabela_de_negocio() throws SQLException {
		var banco = bancoNaV16ComOsClientes();
		var superusuario = banco.comoSuperusuario();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		for (String tabela : List.of("painel_usuario", "painel_permissao", "painel_do_cliente")) {
			assertThat(um(superusuario,
					"SELECT relrowsecurity::text || '/' || relforcerowsecurity::text FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relname = '"
							+ tabela + "'"))
					.as(tabela).isEqualTo("true/true");
		}
		// em toda tabela de negócio (menos as globais), nada ficou sem o FORCE
		assertThat(um(superusuario,
				"SELECT count(*) FROM pg_class WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relrowsecurity AND NOT relforcerowsecurity"))
				.as("nenhuma tabela com RLS sem FORCE").isEqualTo("0");
		// e na prática: a aplicação sem cliente na conexão não lê nenhuma permissão, e a com cliente só as dele
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			try (var rs = s.executeQuery("SELECT count(*) FROM painel_permissao")) {
				rs.next();
				assertThat(rs.getLong(1)).as("sem cliente, zero linhas").isZero();
			}
			try (var rs = s.executeQuery("SELECT count(*) FROM painel_usuario")) {
				rs.next();
				assertThat(rs.getLong(1)).isZero();
			}
		}
		// o dono do schema, sem cliente, também não passa por cima do RLS forçado
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM painel_permissao")) {
			rs.next();
			assertThat(rs.getLong(1)).as("o dono sem cliente também lê zero: o FORCE voltou").isZero();
		}
	}

	@Test
	void cap16_painel_do_cliente_nasce_vazia_com_rls_forcado_e_a_aplicacao_nao_apaga_a_linha() throws SQLException {
		var banco = bancoNaV16ComOsClientes();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		assertThat(um(banco.comoSuperusuario(), "SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
		assertThat(um(banco.comoSuperusuario(), "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'painel_do_cliente', 'SELECT,INSERT,UPDATE')"))
				.isEqualTo("t");
		assertThat(um(banco.comoSuperusuario(), "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'painel_do_cliente', 'DELETE')")).isEqualTo("f");
		assertThat(um(banco.comoSuperusuario(), "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'painel_do_cliente', 'TRUNCATE')"))
				.isEqualTo("f");
		// a linha de um cliente é invisível a outro: a política padrão
		executarNoCliente(banco.comoDonoSemCliente(), A, "INSERT INTO painel_do_cliente (tenant_id) VALUES (" + A + ")");
		try (Connection c = banco.comoAppDoCliente(B).getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM painel_do_cliente")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
		try (Connection c = banco.comoAppDoCliente(B).getConnection(); Statement s = c.createStatement()) {
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute("INSERT INTO painel_do_cliente (tenant_id) VALUES (" + A + ")"))
					.isInstanceOf(SQLException.class);
		}
	}

	@Test
	void cap16_sem_nenhum_cliente_alem_da_instalacao_a_migracao_roda_e_nao_muda_nada() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "19");
		semear(dono, 1, 10, "inst.responsavel", "atendimento_config:editar", "atendimento_sombra:editar");
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		assertThat(permissoes(banco.comoSuperusuario())).containsEntry(10L, "atendimento_config:editar,atendimento_sombra:editar");
		assertThat(um(banco.comoSuperusuario(), "SELECT relforcerowsecurity::text FROM pg_class WHERE relname = 'painel_permissao'")).isEqualTo("true");
	}

	@Test
	void cap16_banco_vazio_na_v16_migra_para_a_v20_sem_erro() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "19");
		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).isEqualTo(UltimaMigracao.TOTAL - 19);
		assertThat(um(banco.comoSuperusuario(), "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void cap16_o_nivel_novo_e_o_maior_das_duas_funcoes_antigas_e_nunca_sobe() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "19");
		for (long cliente : List.of(A, B, C, 5L)) {
			executarNoCliente(dono, cliente, "INSERT INTO cliente (id, nome) VALUES (" + cliente + ", 'Cliente Sintetico " + cliente + "')");
		}
		semear(dono, A, 20, "a.ver.ver", "atendimento_config:ver", "atendimento_sombra:ver");
		semear(dono, B, 30, "b.ver.editar", "atendimento_config:ver", "atendimento_sombra:editar");
		semear(dono, C, 40, "c.editar.ver", "atendimento_config:editar", "atendimento_sombra:ver");
		semear(dono, 5, 50, "e.so.ver", "atendimento_config:ver");
		SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
		var depois = permissoes(banco.comoSuperusuario());
		assertThat(depois.get(20L)).isEqualTo("cliente_config:ver");
		assertThat(depois.get(30L)).isEqualTo("cliente_config:editar");
		assertThat(depois.get(40L)).isEqualTo("cliente_config:editar");
		assertThat(depois.get(50L)).isEqualTo("cliente_config:ver");
	}
}
