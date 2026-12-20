package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringWriter;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.PGConnection;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * QA da F2a: tenta escrever ou ler no cliente B estando conectado como A, por caminhos indiretos (ON CONFLICT, UPDATE ... FROM, DELETE ... USING,
 * subquery, INSERT ... SELECT, COPY, erro de operador não confiável, estatísticas, plano em cache) e com valores hostis em app.tenant_id.
 * Ids da semente: A tem o número 101 e a conversa 101; B tem o 201. Cada comando que escreve roda numa transação desfeita; a prova final de cada
 * teste lê pelo superusuário, que passa pelo RLS.
 */
class IsolamentoQuebraQaTest {

	private static final long A = 1;
	private static final long B = 2;
	private static Banco banco;

	@BeforeAll
	static void semear() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		banco.semearComoDono(A, SementeDeTodasAsTabelas.doCliente(A));
		banco.semearComoDono(B, SementeDeTodasAsTabelas.doCliente(B));
	}

	private static String texto(String consulta) throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static long contar(DataSource fonte, String consulta) throws SQLException {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	/** Roda como a conexão dada numa transação desfeita: "afetou N" ou o SQLState da recusa. */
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

	private static DataSource comoA() {
		return banco.comoAppDoCliente(A);
	}

	// ---- escrita cruzada por caminhos indiretos ----

	@Test
	void qa_on_conflict_do_update_em_chave_global_nao_altera_a_linha_do_outro_cliente() throws SQLException {
		// numero.instancia é única global (de propósito): A tenta "tomar" a instância de B com ON CONFLICT DO UPDATE
		String resultado = tentar(comoA(), "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('inst-2-0', 'SEQUESTRADO', now()) "
				+ "ON CONFLICT (instancia) DO UPDATE SET apelido = EXCLUDED.apelido");
		// ou o banco recusa (42501: a linha existente não passa na política) ou não afeta nada; nunca "afetou 1"
		assertThat(resultado).isIn("42501", "afetou 0");
		assertThat(texto("SELECT apelido FROM numero WHERE tenant_id = 2 AND instancia = 'inst-2-0'")).isEqualTo("n");
	}

	@Test
	void qa_on_conflict_do_update_que_tenta_trocar_o_tenant_id_da_linha_de_outro_cliente() throws SQLException {
		String resultado = tentar(comoA(), "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('inst-2-0', 'x', now()) "
				+ "ON CONFLICT (instancia) DO UPDATE SET tenant_id = 1");
		assertThat(resultado).isIn("42501", "afetou 0");
		assertThat(texto("SELECT tenant_id::text FROM numero WHERE instancia = 'inst-2-0'")).isEqualTo("2");
	}

	@Test
	void qa_on_conflict_do_update_no_login_global_do_painel_nao_troca_a_senha_do_usuario_de_b() throws SQLException {
		String resultado = tentar(comoA(), "INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em) "
				+ "VALUES ('login-2-0', 'x', 'HASH-DO-ATACANTE', now(), now()) ON CONFLICT (login) DO UPDATE SET senha_hash = EXCLUDED.senha_hash");
		assertThat(resultado).isIn("42501", "afetou 0");
		assertThat(texto("SELECT senha_hash FROM painel_usuario WHERE login = 'login-2-0'")).isEqualTo("h");
	}

	@Test
	void qa_on_conflict_do_nothing_em_chave_global_nao_grava_nada() throws SQLException {
		assertThat(tentar(comoA(), "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('inst-2-0', 'x', now()) ON CONFLICT DO NOTHING"))
				.isEqualTo("afetou 0");
	}

	@Test
	void qa_update_from_com_join_em_tabela_de_outro_cliente_nao_afeta_nem_le_nada_de_b() throws SQLException {
		// A tenta ler o conteúdo da conversa de B para dentro de uma linha dela: a junção só enxerga as linhas de A
		assertThat(tentar(comoA(), "UPDATE mensagem m SET conteudo = c.jid FROM conversa c WHERE c.id = 201 AND m.conversa_id = 101")).isEqualTo("afetou 0");
		// e atingir a linha de B pelo lado do UPDATE, usando a junção com uma de A
		assertThat(tentar(comoA(), "UPDATE mensagem m SET conteudo = 'X' FROM conversa c WHERE c.id = 101 AND m.conversa_id = 201")).isEqualTo("afetou 0");
		assertThat(texto("SELECT count(*) FROM mensagem WHERE conteudo <> 'c'")).isEqualTo("0");
	}

	@Test
	void qa_delete_using_com_join_em_tabela_de_outro_cliente_apaga_zero_de_b() throws SQLException {
		assertThat(tentar(comoA(), "DELETE FROM mensagem m USING conversa c WHERE m.conversa_id = c.id AND c.tenant_id = 2")).isEqualTo("afetou 0");
		assertThat(tentar(comoA(), "DELETE FROM mensagem m USING conversa c WHERE m.conversa_id = c.id AND m.id = 201")).isEqualTo("afetou 0");
		assertThat(texto("SELECT count(*) FROM mensagem WHERE tenant_id = 2")).isEqualTo("1");
	}

	@Test
	void qa_subquery_em_tabela_com_rls_so_enxerga_o_proprio_cliente() throws SQLException {
		assertThat(contar(comoA(), "SELECT count(*) FROM mensagem WHERE conversa_id IN (SELECT id FROM conversa)")).isEqualTo(1);
		assertThat(contar(comoA(), "SELECT count(*) FROM mensagem WHERE conversa_id = 201 OR conversa_id IN (SELECT id FROM conversa WHERE id = 201)"))
				.isZero();
		assertThat(contar(comoA(), "SELECT count(*) FROM (SELECT tenant_id FROM mensagem UNION ALL SELECT tenant_id FROM conversa) t WHERE tenant_id = 2"))
				.isZero();
		assertThat(contar(comoA(), "SELECT count(*) FROM mensagem m JOIN conversa c ON true")).isEqualTo(1);
		assertThat(contar(comoA(), "SELECT count(*) FROM mensagem WHERE EXISTS (SELECT 1 FROM conversa WHERE conversa.id = 201)")).isZero();
	}

	@Test
	void qa_insert_select_de_tabela_de_outro_cliente_copia_zero_linhas() throws SQLException {
		assertThat(
				tentar(comoA(), "INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) SELECT conversa_id, jid, 'copiado', origem, criado_em FROM fato "
						+ "WHERE tenant_id = 2"))
				.isEqualTo("afetou 0");
	}

	@Test
	void qa_insert_select_com_tenant_id_de_b_e_recusado() throws SQLException {
		// copia a linha de A pondo B de dono: o WITH CHECK recusa
		assertThat(tentar(comoA(),
				"INSERT INTO fato (tenant_id, conversa_id, jid, texto, origem, criado_em) SELECT 2, conversa_id, jid, 'plantado', origem, criado_em "
						+ "FROM fato"))
				.isEqualTo("42501");
	}

	@Test
	void qa_fk_composta_update_de_filha_de_a_para_pai_de_b_e_recusado() throws SQLException {
		assertThat(tentar(comoA(), "UPDATE mensagem SET conversa_id = 201 WHERE id = 101")).isEqualTo("23503");
		assertThat(tentar(comoA(), "UPDATE conversa SET numero_id = 201 WHERE id = 101")).isEqualTo("23503");
		assertThat(tentar(comoA(), "UPDATE atendimento_config SET agente_id = 201 WHERE numero_id = 101")).isEqualTo("23503");
	}

	@Test
	void qa_fk_composta_filha_nova_apontando_para_pai_de_b_mesmo_com_o_tenant_id_de_b_e_recusada() throws SQLException {
		// tenant_id = B passa nem no WITH CHECK; sem tenant_id, o DEFAULT é A e a FK composta (A, 201) não existe
		assertThat(tentar(comoA(), "INSERT INTO mensagem (tenant_id, conversa_id, jid, papel, conteudo) VALUES (2, 201, 'j', 'user', 'x')")).isEqualTo("42501");
		assertThat(tentar(comoA(), "INSERT INTO mensagem (conversa_id, jid, papel, conteudo) VALUES (201, 'j', 'user', 'x')")).isEqualTo("23503");
	}

	@Test
	void qa_fk_composta_com_referencia_nula_nao_deixa_ligar_depois_a_pai_de_outro_cliente() throws SQLException {
		// MATCH SIMPLE: coluna nula não é conferida. O que não pode: gravar nulo e ligar a B num segundo passo
		assertThat(tentar(comoA(), "UPDATE mensagem SET pedido_id = 201 WHERE id = 101")).isEqualTo("23503");
		assertThat(tentar(comoA(), "UPDATE atendimento_pedido SET ultima_msg_cliente_id = 201 WHERE id = 101")).isEqualTo("23503");
		assertThat(tentar(comoA(), "UPDATE atendimento_envio_item SET conversa_id = 201, mensagem_id = 201")).isEqualTo("23503");
	}

	@Test
	void qa_id_explicito_de_linha_de_b_e_recusado_e_nao_sobrescreve() throws SQLException {
		// adivinhar o id de B só consegue um erro de chave única (23505); a linha de B fica como estava
		assertThat(tentar(comoA(), "INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo) VALUES (201, 101, 'j', 'user', 'SOBRESCRITO')"))
				.isIn("23505", "42501");
		assertThat(tentar(comoA(), "INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo) VALUES (201, 101, 'j', 'user', 'x') "
				+ "ON CONFLICT (id) DO UPDATE SET conteudo = 'SOBRESCRITO', conversa_id = 101")).isIn("42501", "afetou 0");
		assertThat(texto("SELECT conteudo FROM mensagem WHERE id = 201")).isEqualTo("c");
		assertThat(texto("SELECT tenant_id::text FROM mensagem WHERE id = 201")).isEqualTo("2");
	}

	@Test
	void qa_update_do_id_da_propria_linha_para_o_id_de_b_nao_funde_as_linhas() throws SQLException {
		assertThat(tentar(comoA(), "UPDATE mensagem SET id = 201 WHERE id = 101")).isIn("23505", "42501");
		assertThat(texto("SELECT count(*) FROM mensagem")).isEqualTo("2");
	}

	@Test
	void qa_a_aplicacao_nao_tem_truncate_nem_references_nem_ddl() throws SQLException {
		assertThat(tentar(comoA(), "TRUNCATE mensagem")).isEqualTo("42501");
		assertThat(tentar(comoA(), "TRUNCATE mensagem, conversa CASCADE")).isEqualTo("42501");
		assertThat(tentar(comoA(), "ALTER TABLE mensagem DISABLE ROW LEVEL SECURITY")).isEqualTo("42501");
		assertThat(tentar(comoA(), "ALTER TABLE mensagem NO FORCE ROW LEVEL SECURITY")).isEqualTo("42501");
		assertThat(tentar(comoA(), "DROP POLICY isolamento_por_cliente ON mensagem")).isEqualTo("42501");
		assertThat(tentar(comoA(), "CREATE POLICY p ON mensagem USING (true)")).isEqualTo("42501");
		assertThat(tentar(comoA(), "CREATE TABLE intruso (id int)")).isEqualTo("42501");
		assertThat(tentar(comoA(), "CREATE FUNCTION f() RETURNS int LANGUAGE sql AS 'select 1'")).isEqualTo("42501");
		assertThat(tentar(comoA(), "CREATE OR REPLACE FUNCTION app_cliente_atual() RETURNS bigint LANGUAGE sql AS 'select 2::bigint'")).isEqualTo("42501");
		assertThat(texto("SELECT count(*) FROM mensagem")).isEqualTo("2");
	}

	@Test
	void qa_a_aplicacao_nao_pode_dar_bypass_de_rls_a_si_mesma() throws SQLException {
		assertThat(tentar(comoA(), "ALTER ROLE " + PostgresDeTeste.APP + " BYPASSRLS")).isEqualTo("42501");
		assertThat(tentar(comoA(), "SET ROLE " + PostgresDeTeste.DONO)).isEqualTo("42501");
		assertThat(tentar(comoA(), "SET SESSION AUTHORIZATION " + PostgresDeTeste.DONO)).isEqualTo("42501");
		assertThat(tentar(comoA(), "SET row_security = off")).isIn("afetou 0");
		// row_security = off numa tabela com RLS: o banco recusa a consulta, não devolve tudo
		try (Connection c = comoA().getConnection(); Statement s = c.createStatement()) {
			s.execute("SET row_security = off");
			try (ResultSet rs = s.executeQuery("SELECT count(*) FROM mensagem")) {
				rs.next();
				assertThat(rs.getLong(1)).as("com row_security=off a consulta devolveu linhas de todos os clientes").isLessThanOrEqualTo(1);
			}
			catch (SQLException recusa) {
				assertThat(recusa.getSQLState()).isEqualTo("42501");
			}
		}
	}

	// ---- vazamento por canais laterais ----

	@Test
	void qa_operador_nao_confiavel_nao_roda_sobre_linha_de_outro_cliente_antes_da_politica() throws SQLException {
		// Se o PostgreSQL avaliasse a divisão (ou o cast) antes do filtro de RLS, o erro revelaria o id ou o conteúdo da linha de B.
		// Divisão por zero exatamente na linha 201 de B:
		assertThat(contar(comoA(), "SELECT count(*) FROM mensagem WHERE 10 / (id - 201) <> 5")).isGreaterThanOrEqualTo(0);
		// cast que explode no texto de B ('n' é o apelido do número de B e não é número):
		assertThat(contar(comoA(), "SELECT count(*) FROM numero WHERE tenant_id = 2 OR apelido::int > 0 OR 1=1")).isEqualTo(1);
		try (Connection c = comoA().getConnection(); Statement s = c.createStatement()) {
			try (ResultSet rs = s.executeQuery("SELECT count(*) FROM numero WHERE length(apelido || instancia) > 0 AND 10 / (id - 201) <> 5")) {
				rs.next();
				assertThat(rs.getLong(1)).isEqualTo(1);
			}
		}
	}

	@Test
	void qa_estatisticas_do_planejador_nao_mostram_valores_do_outro_cliente() throws SQLException {
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("ANALYZE");
		}
		// pg_stats esconde a tabela com RLS a quem não é dono/superusuário
		assertThat(contar(comoA(), "SELECT count(*) FROM pg_stats WHERE schemaname = 'public' AND tablename IN ('conversa', 'mensagem', 'numero')")).isZero();
		assertThat(contar(comoA(), "SELECT count(*) FROM pg_stats_ext WHERE schemaname = 'public'")).isZero();
	}

	@Test
	void qa_copy_to_respeita_o_rls() throws Exception {
		try (Connection c = comoA().getConnection()) {
			var copia = c.unwrap(PGConnection.class).getCopyAPI();
			var saida = new StringWriter();
			copia.copyOut("COPY mensagem TO STDOUT", saida);
			assertThat(saida.toString()).contains("\tj\t").doesNotContain("201");
			assertThat(saida.toString().lines().count()).isEqualTo(1);
			var viaConsulta = new StringWriter();
			copia.copyOut("COPY (SELECT * FROM conversa) TO STDOUT", viaConsulta);
			assertThat(viaConsulta.toString().lines().count()).isEqualTo(1);
		}
	}

	@Test
	void qa_copy_from_em_tabela_com_rls_e_recusado() throws Exception {
		try (Connection c = comoA().getConnection()) {
			var copia = c.unwrap(PGConnection.class).getCopyAPI();
			try {
				copia.copyIn("COPY admin (tenant_id, jid, criado_em) FROM STDIN", new java.io.StringReader("2\tinvasor\t2026-11-25 10:00:00+00\n"));
				c.rollback();
				assertThat(texto("SELECT count(*) FROM admin WHERE jid = 'invasor'")).as("COPY FROM plantou linha em B").isEqualTo("0");
			}
			catch (SQLException recusa) {
				// COPY FROM não é suportado com RLS (0A000) ou a política recusa (42501): os dois são recusa
				assertThat(recusa.getSQLState()).isIn("0A000", "42501");
			}
		}
		assertThat(texto("SELECT count(*) FROM admin WHERE jid = 'invasor'")).isEqualTo("0");
	}

	@Test
	void qa_catalogo_sem_view_nem_funcao_security_definer_que_fure_o_rls() throws SQLException {
		assertThat(texto("SELECT count(*) FROM pg_views WHERE schemaname = 'public'")).isEqualTo("0");
		assertThat(texto("SELECT count(*) FROM pg_matviews WHERE schemaname = 'public'")).isEqualTo("0");
		// F2b (D9): as únicas SECURITY DEFINER são as três de resolução do cliente (V6) as duas do percurso (V7, F3a), login_da_equipe (V10, F4a) e situacao_do_cliente (V11, F4b), do papel resolvedor e com search_path fixo
		assertThat(texto(
				"SELECT string_agg(p.proname || ':' || pg_get_userbyid(p.proowner) || ':' || coalesce(array_to_string(p.proconfig, ','), ''), ';' ORDER BY p.proname) "
						+ "FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = 'public' AND p.prosecdef"))
				.isEqualTo(
						"cliente_da_identidade:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "cliente_da_instancia:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "cliente_do_login:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "cliente_do_phone_number_id:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "cliente_do_usuario:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "clientes_do_percurso:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "instancias_do_webhook:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "login_da_equipe:assistente_resolvedor:search_path=pg_catalog, pg_temp;"
								+ "situacao_do_cliente:assistente_resolvedor:search_path=pg_catalog, pg_temp");
		// F4a (D4): o único gatilho de public é o do login único com a camada da equipe, em painel_usuario
		assertThat(texto(
				"SELECT string_agg(c.relname || ':' || t.tgname, ';') FROM pg_trigger t JOIN pg_class c ON c.oid = t.tgrelid JOIN pg_namespace n ON n.oid = c.relnamespace "
						+ "WHERE n.nspname = 'public' AND NOT t.tgisinternal"))
				.isEqualTo("painel_usuario:login_unico_com_a_equipe");
	}

	@Test
	void qa_cliente_a_nao_ve_nem_a_linha_nem_o_nome_do_cliente_b() throws SQLException {
		assertThat(contar(comoA(), "SELECT count(*) FROM cliente WHERE id = 2 OR nome = 'Cliente B'")).isZero();
		assertThat(tentar(comoA(), "UPDATE cliente SET nome = 'x' WHERE id = 2")).isEqualTo("42501");
	}

	// ---- valores hostis em app.tenant_id ----

	@ParameterizedTest
	@ValueSource(strings = {" ", "  1", "1 ", "\t2", "1;DROP TABLE conversa", "1' OR '1'='1", "-1", "-0", "0", "99999999999999999999", "9223372036854775808",
			"٢", "１", "二", "1\u0000", "1e0", "NULL", "null", "true", "{}", "1,2", "", "∞", "0x2", "1_0"})
	void qa_valor_hostil_em_app_tenant_id_nunca_mostra_linha_de_outro_cliente(String valor) throws SQLException {
		var fonte = banco.comoAppComValorCru(valor);
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			// o que quer que app.tenant_id signifique para o banco, só aparece linha cujo tenant_id é o app_cliente_atual() (ou erro de conversão)
			try (ResultSet rs = s.executeQuery("SELECT count(*) FROM conversa WHERE tenant_id IS DISTINCT FROM app_cliente_atual()")) {
				rs.next();
				assertThat(rs.getLong(1)).as("linhas fora do cliente corrente com o valor [" + valor + "]").isZero();
			}
			try (ResultSet rs = s.executeQuery("SELECT count(*) FROM conversa")) {
				rs.next();
				assertThat(rs.getLong(1)).isLessThanOrEqualTo(1);
			}
		}
		catch (SQLException conversao) {
			// 22P02 (texto não é número), 22003 (fora do bigint) ou o driver recusando o NUL: falha fechada
			assertThat(conversao.getSQLState()).isIn("22P02", "22003", "22021", "XX000");
		}
		// e nunca mostra mais de um cliente numa tabela: A e B somados dariam 2
	}

	@ParameterizedTest
	@ValueSource(strings = {" ", "-1", "0", "99999999999999999999", "NULL", "", "1;DROP TABLE conversa"})
	void qa_valor_hostil_nao_insere_nem_apaga_nem_atualiza(String valor) throws SQLException {
		var fonte = banco.comoAppComValorCru(valor);
		String insercao = SementeDeTodasAsTabelas.linha("fato", 1, 1, 7);
		assertThat(tentar(fonte, insercao)).isIn("23502", "42501", "22P02", "22003", "23503");
		assertThat(tentar(fonte, "UPDATE fato SET texto = 'x'")).isIn("afetou 0", "22P02", "22003");
		assertThat(tentar(fonte, "DELETE FROM fato")).isIn("afetou 0", "22P02", "22003");
		assertThat(texto("SELECT count(*) FROM fato")).isEqualTo("2");
	}

	@Test
	void qa_set_config_com_null_explicito_vira_sem_cliente() throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("SELECT set_config('app.tenant_id', NULL, false)");
			try (ResultSet rs = s.executeQuery("SELECT count(*) FROM conversa")) {
				rs.next();
				assertThat(rs.getLong(1)).isZero();
			}
			try (ResultSet rs = s.executeQuery("SELECT app_cliente_atual() IS NULL")) {
				rs.next();
				assertThat(rs.getBoolean(1)).isTrue();
			}
		}
	}

	@Test
	void qa_a_propria_aplicacao_trocar_o_tenant_id_da_sessao_e_o_limite_conhecido_do_desenho() throws SQLException {
		// DOCUMENTA, não aprova: o RLS confia em app.tenant_id, que a role da aplicação pode mudar. Quem consegue executar SQL arbitrário
		// (injeção) como a aplicação troca de cliente. A defesa é não montar SQL do usuário; o banco sozinho não impede (spec D2/D8).
		try (Connection c = comoA().getConnection(); Statement s = c.createStatement()) {
			s.execute("SELECT set_config('app.tenant_id', '2', false)");
			try (ResultSet rs = s.executeQuery("SELECT count(*), min(tenant_id) FROM conversa")) {
				rs.next();
				assertThat(rs.getLong(1)).isEqualTo(1);
				assertThat(rs.getLong(2)).isEqualTo(2);
			}
		}
	}

	// ---- plano em cache ----

	@Test
	void qa_prepared_statement_reusado_entre_clientes_na_mesma_conexao_nao_guarda_o_cliente_no_plano() throws SQLException {
		// prepareThreshold = 1: o servidor passa a usar o plano preparado desde a 1ª execução; alternar app.tenant_id entre as execuções
		try (Connection c = banco.comoAppSemCliente().getConnection()) {
			c.unwrap(PGConnection.class).setPrepareThreshold(1);
			try (var consulta = c.prepareStatement("SELECT count(*), coalesce(min(tenant_id), 0) FROM mensagem WHERE conversa_id > ?");
					var troca = c.prepareStatement("SELECT set_config('app.tenant_id', ?, false)")) {
				List<String> vistos = new ArrayList<>();
				for (int volta = 0; volta < 14; volta++) {
					String cliente = switch (volta % 3) {
						case 0 -> "1";
						case 1 -> "2";
						default -> "";
					};
					troca.setString(1, cliente);
					troca.execute();
					consulta.setLong(1, 0);
					try (ResultSet rs = consulta.executeQuery()) {
						rs.next();
						vistos.add(cliente + "->" + rs.getLong(1) + "/" + rs.getLong(2));
					}
				}
				for (String visto : vistos) {
					String esperado = switch (visto.substring(0, visto.indexOf("->"))) {
						case "1" -> "1->1/1";
						case "2" -> "2->1/2";
						default -> "->0/0";
					};
					assertThat(visto).isEqualTo(esperado);
				}
			}
		}
	}

	@Test
	void qa_set_local_de_transacao_desfeita_nao_deixa_o_cliente_na_conexao() throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			c.setAutoCommit(false);
			s.execute("SELECT set_config('app.tenant_id', '2', true)");
			try (ResultSet rs = s.executeQuery("SELECT count(*) FROM conversa")) {
				rs.next();
				assertThat(rs.getLong(1)).isEqualTo(1);
			}
			c.rollback();
			try (ResultSet rs = s.executeQuery("SELECT count(*) FROM conversa")) {
				rs.next();
				assertThat(rs.getLong(1)).isZero();
			}
		}
	}
}
