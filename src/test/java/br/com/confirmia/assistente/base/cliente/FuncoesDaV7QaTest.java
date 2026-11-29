package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * QA da F3a (V7, D2 e D5): as funções {@code clientes_do_percurso()} e {@code instancias_do_webhook()} sob ataque: chamada como PUBLIC, search_path
 * hostil com tabela temporária que imita {@code cliente}/{@code numero}, SET ROLE, e o que o papel resolvedor pode (só SELECT nas colunas combinadas).
 */
class FuncoesDaV7QaTest {

	private static final String SEM_GRANT = "qa_sem_grant_v7";
	private static Banco banco;

	@BeforeAll
	static void semear() throws SQLException {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'B', 'ativo')");
		banco.semearComoDono(1, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (11, 'inst-a', 'A', false, true, "
				+ "'conectado', now())");
		banco.semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (21, 'inst-b', 'B', false, true, "
				+ "'conectado', now())");
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE ROLE " + SEM_GRANT + " NOLOGIN");
		}
	}

	@AfterAll
	static void limpar() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("DROP ROLE IF EXISTS " + SEM_GRANT);
		}
	}

	private static String um(Connection c, String sql) throws SQLException {
		try (Statement s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
	}

	@Test
	void caf3_1_qa_nenhuma_das_duas_funcoes_e_executavel_por_public_e_so_a_aplicacao_e_o_dono_executam() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection()) {
			for (String funcao : List.of("clientes_do_percurso", "instancias_do_webhook")) {
				String acl = um(c, "SELECT proacl::text FROM pg_proc WHERE proname = '" + funcao + "'");
				assertThat(acl).as(funcao).doesNotContain("{=X").doesNotContain(",=X");
				assertThat(acl).as(funcao).contains(PostgresDeTeste.APP + "=X");
				assertThat(um(c, "SELECT prosecdef FROM pg_proc WHERE proname = '" + funcao + "'")).isEqualTo("t");
				assertThat(um(c, "SELECT proconfig::text FROM pg_proc WHERE proname = '" + funcao + "'")).contains("search_path=pg_catalog, pg_temp");
				assertThat(um(c, "SELECT pg_get_userbyid(proowner) FROM pg_proc WHERE proname = '" + funcao + "'"))
						.isEqualTo(SchemaDoPostgres.PAPEL_RESOLVEDOR);
			}
		}
	}

	@Test
	void caf3_1_qa_um_papel_sem_grant_nao_chama_as_funcoes() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("SET ROLE " + SEM_GRANT);
			assertThatThrownBy(() -> s.executeQuery("SELECT * FROM clientes_do_percurso()")).isInstanceOf(SQLException.class)
					.hasMessageContaining("permission");
			s.execute("RESET ROLE");
			s.execute("SET ROLE " + SEM_GRANT);
			assertThatThrownBy(() -> s.executeQuery("SELECT * FROM instancias_do_webhook()")).isInstanceOf(SQLException.class)
					.hasMessageContaining("permission");
		}
	}

	@Test
	void caf3_1_qa_search_path_hostil_com_tabela_temporaria_falsa_nao_muda_o_resultado() throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TEMP TABLE cliente (id bigint, situacao text, nome text)");
			s.execute("INSERT INTO cliente VALUES (999, 'ativo', 'falso')");
			s.execute("CREATE TEMP TABLE numero (instancia text)");
			s.execute("INSERT INTO numero VALUES ('inst-falsa')");
			s.execute("SET search_path = pg_temp, public");
			var ids = new ArrayList<Long>();
			try (var rs = s.executeQuery("SELECT id FROM clientes_do_percurso()")) {
				while (rs.next()) {
					ids.add(rs.getLong(1));
				}
			}
			assertThat(ids).containsExactly(1L, 2L);
			var instancias = new ArrayList<String>();
			try (var rs = s.executeQuery("SELECT * FROM instancias_do_webhook()")) {
				while (rs.next()) {
					instancias.add(rs.getString(1));
				}
			}
			assertThat(instancias).containsExactlyInAnyOrder("inst-a", "inst-b");
		}
	}

	@Test
	void caf3_11_qa_instancias_de_todos_os_clientes_com_qualquer_cliente_na_conexao_e_sem_nenhum() throws SQLException {
		for (var fonte : List.of(banco.comoAppSemCliente(), banco.comoAppDoCliente(1), banco.comoAppDoCliente(2), banco.comoAppDoCliente(424242))) {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery("SELECT * FROM instancias_do_webhook()")) {
				var instancias = new ArrayList<String>();
				while (rs.next()) {
					instancias.add(rs.getString(1));
				}
				assertThat(instancias).containsExactlyInAnyOrder("inst-a", "inst-b");
			}
		}
		try (Connection c = banco.comoAppSemCliente().getConnection()) {
			assertThat(um(c, "SELECT count(*) FROM numero")).as("a tabela segue fechada").isEqualTo("0");
		}
	}

	@Test
	void caf3_1_qa_o_resolvedor_so_le_o_combinado_e_nao_escreve_nem_cria_nada() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection()) {
			String r = SchemaDoPostgres.PAPEL_RESOLVEDOR;
			// só o que a V14 (C1, D22) deu para criar o cliente e mudar a situação dele (a V28 acrescenta o UPDATE de painel_auditoria.login, da função que anonimiza a auditoria dos recusados) (equipe.criar_cliente, equipe.mudar_situacao_do_cliente e a criação completa, CAC.2: colunas de painel_usuario, painel_permissao, painel_auditoria e equipe.ativacao); nenhuma outra escrita (a V31 acrescenta o INSERT de equipe.codigo para as funções de convite, que só gravam o código 'convite' do cliente da conexão; o DELETE dessa tabela é conferido abaixo)
			assertThat(um(c,
					"SELECT string_agg(table_name || '.' || column_name || ':' || privilege_type, ',' ORDER BY table_name, column_name, privilege_type) "
							+ "FROM information_schema.column_privileges WHERE grantee = '" + r + "' AND privilege_type <> 'SELECT'"))
					.isEqualTo(
							"aceite.aceito_em:INSERT,aceite.agente:INSERT,aceite.documento:INSERT,aceite.ip:INSERT,aceite.origem:INSERT,aceite.sha256:INSERT,aceite.tenant_id:INSERT,aceite.usuario_id:INSERT,aceite.versao:INSERT,ativacao.aprovado_em:UPDATE,ativacao.aprovado_por:UPDATE,ativacao.cliente_id:INSERT,ativacao.criado_em:INSERT,ativacao.criado_por:INSERT,ativacao.motivo_recusa:UPDATE,ativacao.nicho:INSERT,ativacao.origem:INSERT,ativacao.recusado_em:UPDATE,ativacao.responsavel_usuario_id:INSERT,cadastro.verificado_em:UPDATE,cliente.nome:INSERT,cliente.nome:UPDATE,cliente.situacao:INSERT,cliente.situacao:UPDATE,codigo.cliente_id:INSERT,codigo.criado_em:INSERT,codigo.expira_em:INSERT,codigo.hash:INSERT,codigo.tipo:INSERT,codigo.usado_em:UPDATE,codigo.usuario_id:INSERT,conta.atualizado_em:INSERT,conta.atualizado_em:UPDATE,conta.cliente_id:INSERT,conta.criado_em:INSERT,conta.documento:INSERT,conta.documento:UPDATE,conta.email_cobranca:INSERT,conta.email_cobranca:UPDATE,conta.razao_social:INSERT,conta.razao_social:UPDATE,dados_cadastrais.alterado_por_id:INSERT,dados_cadastrais.alterado_por_tipo:INSERT,dados_cadastrais.bairro:INSERT,dados_cadastrais.cep:INSERT,dados_cadastrais.cidade:INSERT,dados_cadastrais.cliente_id:INSERT,dados_cadastrais.codigo_ibge:INSERT,dados_cadastrais.complemento:INSERT,dados_cadastrais.criado_em:INSERT,dados_cadastrais.documento:INSERT,dados_cadastrais.email_fiscal:INSERT,dados_cadastrais.logradouro:INSERT,dados_cadastrais.nome_do_negocio:INSERT,dados_cadastrais.nome_legal:INSERT,dados_cadastrais.numero:INSERT,dados_cadastrais.origem:INSERT,dados_cadastrais.responsavel_cpf:INSERT,dados_cadastrais.responsavel_email:INSERT,dados_cadastrais.responsavel_nome:INSERT,dados_cadastrais.responsavel_papel:INSERT,dados_cadastrais.responsavel_telefone:INSERT,dados_cadastrais.tipo_pessoa:INSERT,dados_cadastrais.uf:INSERT,dados_cadastrais.versao:INSERT,identidade_do_usuario.criado_em:INSERT,identidade_do_usuario.tenant_id:INSERT,identidade_do_usuario.tipo:INSERT,identidade_do_usuario.usuario_id:INSERT,identidade_do_usuario.valor:INSERT,identidade_do_usuario.verificado_em:INSERT,painel_auditoria.alvo:INSERT,painel_auditoria.criado_em:INSERT,painel_auditoria.login:INSERT,painel_auditoria.login:UPDATE,painel_auditoria.metodo:INSERT,painel_auditoria.rota:INSERT,painel_auditoria.status:INSERT,painel_auditoria.tenant_id:INSERT,painel_auditoria.usuario_id:INSERT,painel_permissao.funcao:INSERT,painel_permissao.nivel:INSERT,painel_permissao.tenant_id:INSERT,painel_permissao.usuario_id:INSERT,painel_usuario.ativo:INSERT,painel_usuario.atualizado_em:INSERT,painel_usuario.atualizado_em:UPDATE,painel_usuario.criado_em:INSERT,painel_usuario.login:INSERT,painel_usuario.nome:INSERT,painel_usuario.senha_hash:INSERT,painel_usuario.senha_hash:UPDATE,painel_usuario.tenant_id:INSERT,painel_usuario.trocar_senha:INSERT,painel_usuario.trocar_senha:UPDATE,painel_usuario.versao_sessao:UPDATE");
			assertThat(um(c, "SELECT count(*) FROM information_schema.table_privileges WHERE grantee = '" + r + "' AND privilege_type <> 'SELECT'"))
					.as("só o DELETE de equipe.codigo da V31 (descartar convite); a V33 só dá INSERT por coluna").isEqualTo("1");
			assertThat(um(c,
					"SELECT string_agg(table_schema || '.' || table_name || ':' || privilege_type, ',') FROM information_schema.table_privileges WHERE grantee = '"
							+ r
							+ "' AND privilege_type <> 'SELECT'"))
					.as("V31: só o DELETE de equipe.codigo (descartar convites)").isEqualTo("equipe.codigo:DELETE");
			assertThat(um(c, "SELECT has_schema_privilege('" + r + "', 'public', 'CREATE')")).isEqualTo("f");
			assertThat(um(c, "SELECT has_column_privilege('" + r + "', 'numero', 'apelido', 'SELECT')")).isEqualTo("f");
			// a V11 (F4b) acrescentou a coluna nome: é a que equipe.clientes() devolve à equipe; as de mais do cliente seguem fechadas
			assertThat(um(c, "SELECT has_column_privilege('" + r + "', 'cliente', 'nome', 'SELECT')")).isEqualTo("t");
			assertThat(um(c, "SELECT has_column_privilege('" + r + "', 'cliente', 'criado_em', 'SELECT')")).isEqualTo("f");
			assertThat(um(c, "SELECT rolsuper OR rolcreaterole OR rolcreatedb OR rolcanlogin FROM pg_roles WHERE rolname = '" + r + "'")).isEqualTo("f");
		}
	}
}
