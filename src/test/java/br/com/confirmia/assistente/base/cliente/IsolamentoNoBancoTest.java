package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * O banco recusa o que o cliente não é dono (spec F2a, CAF2.4 e CAF2.5): dois clientes com dados equivalentes nas 27 tabelas de negócio (lidas do
 * catálogo, não de uma lista à mão), a aplicação conectada como um deles ou sem nenhum. Tudo o que escreve roda numa transação desfeita no fim.
 */
class IsolamentoNoBancoTest {

	private static final long A = 1;
	private static final long B = 2;
	private static Banco banco;
	private static List<String> tabelas;
	/** Chave primária derivada do pai: só uma linha por conversa, número ou usuário. */
	private static final List<String> UMA_POR_PAI = List.of("memoria_numero", "memoria_contato", "perfil", "painel_permissao", "atendimento_config",
			"atendimento_conversa", "retomada_config",
			"identidade_do_usuario", "conversa_leitura", "agenda_numero", "agenda_servico_recurso", "agenda_envio_numero",
			"numero_meta", "meta_custo_diario");

	/** Só inclusão (V28): a aplicação só lê e insere; UPDATE e DELETE são recusados por privilégio (42501), de qualquer cliente, antes do RLS. */
	private static final List<String> SO_INCLUSAO = List.of("painel_auditoria", "agenda_evento");

	@BeforeAll
	static void semear() throws SQLException {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(A, SementeDeTodasAsTabelas.doCliente(A));
		banco.semearComoDono(B, SementeDeTodasAsTabelas.doCliente(B));
		tabelas = new ArrayList<>();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' "
						+ "AND c.relkind = 'r' AND EXISTS (SELECT 1 FROM pg_attribute a WHERE a.attrelid = c.oid AND a.attname = 'tenant_id' AND NOT a.attisdropped) "
						// as duas da V8 (F3b), o aceite da V14 (C1) e o painel_do_cliente da V20 (P2) têm outra regra (só lê o limite; só lê e insere o aviso e o aceite; só lê, insere e atualiza o painel): o relatório emitido da V21 (R1) só lê e insere; o formulário de ativação da V22 (C3) tem a chave primária no tenant_id (uma linha por cliente, como o limite) e o teste próprio é o FuncoesDaAtivacaoNoBancoTest; o valor médio da V26 (R3) não se apaga; o aviso jurídico e o registro de acesso da V27 (J) só leem, inserem e apagam; teste próprio (PainelDoClienteNoBancoTest e RelatoriosEntreClientesTest e ConfigDoRelatorioTest)
						+ "AND c.relname NOT IN ('meta', 'log_servidor', 'painel_passe_usado', 'limite_do_cliente', 'aviso_de_limite', 'aceite', 'painel_do_cliente', 'relatorio_emitido', 'formulario_de_ativacao', 'relatorio_config', 'aviso_juridico', 'registro_de_acesso', 'contato_ignorado') ORDER BY c.relname")) {
			while (rs.next()) {
				tabelas.add(rs.getString(1));
			}
		}
	}

	static List<String> tabelas() {
		return tabelas;
	}

	private static long contar(DataSource fonte, String consulta) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	/** Roda o comando numa transação que é desfeita; devolve as linhas afetadas, ou o SQLState se o banco recusou. */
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

	private static String comTenant(String insercao, long cliente) {
		return insercao.replaceFirst("INSERT INTO (\\w+) \\(", "INSERT INTO $1 (tenant_id, ").replaceFirst("VALUES \\(", "VALUES (" + cliente + ", ");
	}

	@Test
	void a_semente_cobre_exatamente_as_tabelas_de_negocio_do_catalogo() {
		assertThat(tabelas).hasSize(57).containsExactlyInAnyOrderElementsOf(SementeDeTodasAsTabelas.tabelas());
	}

	@ParameterizedTest
	@MethodSource("tabelas")
	void caf2_4_o_cliente_so_ve_as_linhas_dele(String tabela) throws SQLException {
		assertThat(contar(banco.comoAppDoCliente(A), "SELECT count(*) FROM " + tabela)).as(tabela + " como A").isEqualTo(1);
		assertThat(contar(banco.comoAppDoCliente(B), "SELECT count(*) FROM " + tabela)).as(tabela + " como B").isEqualTo(1);
		assertThat(contar(banco.comoAppDoCliente(A), "SELECT count(*) FROM " + tabela + " WHERE tenant_id = " + B)).as(tabela + ": filtrar por B como A")
				.isZero();
		// e o dado de A existe de verdade (o superusuário passa pelo RLS): 1 de cada
		assertThat(contar(banco.comoSuperusuario(), "SELECT count(*) FROM " + tabela)).isEqualTo(2);
	}

	@ParameterizedTest
	@MethodSource("tabelas")
	void caf2_4_update_e_delete_em_linha_de_outro_cliente_afetam_zero_linhas(String tabela) throws SQLException {
		var comoA = banco.comoAppDoCliente(A);
		if (SO_INCLUSAO.contains(tabela)) {
			assertThat(tentar(comoA, "UPDATE " + tabela + " SET tenant_id = tenant_id WHERE tenant_id = " + B)).as(tabela + " update de outro")
					.isEqualTo("42501");
			assertThat(tentar(comoA, "UPDATE " + tabela + " SET tenant_id = tenant_id")).as(tabela + " update do próprio").isEqualTo("42501");
			assertThat(tentar(comoA, "DELETE FROM " + tabela + " WHERE tenant_id = " + B)).as(tabela + " delete de outro").isEqualTo("42501");
			assertThat(tentar(comoA, "DELETE FROM " + tabela)).as(tabela + " delete do próprio").isEqualTo("42501");
			assertThat(contar(banco.comoSuperusuario(), "SELECT count(*) FROM " + tabela)).isEqualTo(2);
			return;
		}
		assertThat(tentar(comoA, "UPDATE " + tabela + " SET tenant_id = tenant_id WHERE tenant_id = " + B)).as(tabela + " update").isEqualTo("afetou 0");
		assertThat(tentar(comoA, "DELETE FROM " + tabela + " WHERE tenant_id = " + B)).as(tabela + " delete").isEqualTo("afetou 0");
		// o de A é alterável e apagável
		assertThat(tentar(comoA, "UPDATE " + tabela + " SET tenant_id = tenant_id")).isEqualTo("afetou 1");
		// apagar o próprio: numero e conversa têm filhas sem cascade (23503); o resto apaga a linha de A e só ela
		assertThat(tentar(comoA, "DELETE FROM " + tabela)).as(tabela + " delete só do próprio").isIn("afetou 1", "23503");
		// nada mudou: as duas linhas seguem lá
		assertThat(contar(banco.comoSuperusuario(), "SELECT count(*) FROM " + tabela)).isEqualTo(2);
		// passar a linha para o outro cliente também é recusado (WITH CHECK do UPDATE): 42501 = insufficient_privilege (violação da política)
		assertThat(tentar(comoA, "UPDATE " + tabela + " SET tenant_id = " + B)).as(tabela + " mudar o dono da linha").isEqualTo("42501");
	}

	@ParameterizedTest
	@MethodSource("tabelas")
	void caf2_4_insert_com_tenant_id_de_outro_cliente_e_recusado(String tabela) throws SQLException {
		String linha = comTenant(SementeDeTodasAsTabelas.linha(tabela, A, A, 1), B);
		assertThat(tentar(banco.comoAppDoCliente(A), linha)).as(linha).isEqualTo("42501");
		// o mesmo insert, sem o tenant_id forçado, é do cliente da conexão e entra (a prova de que a recusa é do tenant_id e não do SQL); as tabelas
		// cuja chave primária é a do pai (uma linha por pai) já têm a linha da semente
		if (!UMA_POR_PAI.contains(tabela)) {
			assertThat(tentar(banco.comoAppDoCliente(A), SementeDeTodasAsTabelas.linha(tabela, A, A, 1))).as(tabela + " do próprio cliente")
					.startsWith("afetou 1");
		}
	}

	@ParameterizedTest
	@MethodSource("tabelas")
	void caf2_4_insert_apontando_para_id_de_outro_cliente_e_recusado_pela_fk_composta(String tabela) throws SQLException {
		if (!SementeDeTodasAsTabelas.temFkDeNegocio(tabela)) {
			return;
		}
		String linha = SementeDeTodasAsTabelas.linha(tabela, A, B, 1);
		// 23503 = foreign_key_violation: o pai (A, id de B) não existe. Nas tabelas de uma linha por pai a chave primária (que não passa pelo RLS) acusa
		// antes a linha de B: 23505 = unique_violation (também recusa; é o que D7 deixou como está)
		String esperado = tentar(banco.comoAppDoCliente(A), linha);
		if (UMA_POR_PAI.contains(tabela)) {
			assertThat(esperado).as(linha).isIn("23503", "23505");
		}
		else {
			assertThat(esperado).as(linha).isEqualTo("23503");
		}
	}

	@ParameterizedTest
	@MethodSource("tabelas")
	void caf2_5_sem_cliente_na_conexao_le_zero_linhas_e_nao_insere(String tabela) throws SQLException {
		var semCliente = banco.comoAppSemCliente();
		assertThat(contar(semCliente, "SELECT count(*) FROM " + tabela)).as(tabela).isZero();
		// DEFAULT app_cliente_atual() é NULL: o NOT NULL (23502) ou a política (42501) recusa
		assertThat(tentar(semCliente, SementeDeTodasAsTabelas.linha(tabela, A, A, 1))).as(tabela + " insert").isIn("23502", "42501");
		String semEfeito = SO_INCLUSAO.contains(tabela) ? "42501" : "afetou 0";
		assertThat(tentar(semCliente, "UPDATE " + tabela + " SET tenant_id = tenant_id")).as(tabela + " update").isEqualTo(semEfeito);
		assertThat(tentar(semCliente, "DELETE FROM " + tabela)).as(tabela + " delete").isEqualTo(semEfeito);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "99"})
	void caf2_5_cliente_que_nao_existe_le_zero_linhas_em_toda_tabela(String valor) throws SQLException {
		for (String tabela : tabelas) {
			assertThat(contar(banco.comoAppComValorCru(valor), "SELECT count(*) FROM " + tabela)).as(tabela + " com " + valor).isZero();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", "1.5", "1x", "um"})
	void caf2_5_valor_que_nao_e_numero_falha_fechado(String valor) throws SQLException {
		// 22P02 = invalid_text_representation (a conversão para bigint)
		assertThat(tentar(banco.comoAppComValorCru(valor), "SELECT count(*) FROM conversa")).isEqualTo("22P02");
		assertThat(tentar(banco.comoAppComValorCru(valor), SementeDeTodasAsTabelas.linha("numero", A, A, 1))).isEqualTo("22P02");
	}

	@Test
	void caf2_5_valor_com_espaco_e_lido_como_o_numero_mas_a_aplicacao_nunca_o_manda() throws SQLException {
		// o bigint do PostgreSQL ignora o espaço; ClienteNaConexao só escreve o id (toString de um long positivo)
		assertThat(contar(banco.comoAppComValorCru(" 1"), "SELECT count(*) FROM conversa")).isEqualTo(1);
	}

	@Test
	void caf2_4_o_cliente_enxerga_so_a_propria_linha_e_nao_escreve_em_cliente() throws SQLException {
		assertThat(contar(banco.comoAppDoCliente(A), "SELECT count(*) FROM cliente")).isEqualTo(1);
		assertThat(contar(banco.comoAppDoCliente(A), "SELECT id FROM cliente")).isEqualTo(A);
		assertThat(contar(banco.comoAppDoCliente(B), "SELECT id FROM cliente")).isEqualTo(B);
		assertThat(contar(banco.comoAppSemCliente(), "SELECT count(*) FROM cliente")).isZero();
		var comoA = banco.comoAppDoCliente(A);
		// 42501 = insufficient_privilege: a aplicação só tem SELECT em cliente e nenhum acesso a parceiro
		assertThat(tentar(comoA, "INSERT INTO cliente (id, nome) VALUES (3, 'x')")).isEqualTo("42501");
		assertThat(tentar(comoA, "UPDATE cliente SET nome = 'x'")).isEqualTo("42501");
		assertThat(tentar(comoA, "DELETE FROM cliente")).isEqualTo("42501");
		assertThat(tentar(comoA, "SELECT 1 FROM parceiro")).isEqualTo("42501");
		assertThat(tentar(comoA, "SELECT 1 FROM flyway_schema_history")).isEqualTo("42501");
	}

	@Test
	void caf2_4_as_tabelas_globais_seguem_visiveis_a_qualquer_cliente() throws SQLException {
		banco.semearComoDono(A, "INSERT INTO meta (chave, valor) VALUES ('k', 'v')",
				"INSERT INTO log_servidor (criado_em, nivel, origem, mensagem) VALUES (now(), 'INFO', 'o', 'm')",
				"INSERT INTO painel_passe_usado (jti, usado_em) VALUES ('jti-1', now())");
		for (String tabela : List.of("meta", "log_servidor", "painel_passe_usado")) {
			assertThat(contar(banco.comoAppDoCliente(B), "SELECT count(*) FROM " + tabela)).as(tabela).isEqualTo(1);
			assertThat(contar(banco.comoAppSemCliente(), "SELECT count(*) FROM " + tabela)).as(tabela).isEqualTo(1);
		}
	}
}
