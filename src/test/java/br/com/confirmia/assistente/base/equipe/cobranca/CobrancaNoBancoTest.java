package br.com.confirmia.assistente.base.equipe.cobranca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * Spec A, CAA.1: as tabelas novas da cobrança estão na camada da equipe (RLS ligada e forçada, só a política da camada), a aplicação não altera nem apaga onde não deve, uma conexão
 * de cliente lê zero linhas, a semente tem os dois planos (marcenaria inativa) e as quatro versões de preço confirmadas pelo dono, e a condição sem motivo (ou com motivo fora de 3 a 500)
 * é recusada pelo banco. As duas funções novas só respondem na camada ou ao próprio cliente.
 */
class CobrancaNoBancoTest {

	private static Banco banco;

	@BeforeAll
	static void semear() throws SQLException {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('ana', 'Ana', 'x', 'equipe', now(), now())");
			s.execute("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, preco_id, criado_em, atualizado_em) "
					+ "VALUES (1, 1, 'mensal', 'ativa', (SELECT id FROM equipe.preco_do_plano WHERE plano_id = 1 AND periodicidade = 'mensal'), now(), now())");
			s.execute(
					"INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) VALUES (2, 1, 'mensal', 'ativa', now(), now())");
			s.execute(
					"INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) VALUES (1, 1, 'desconto_valor', 100, current_date, 'sintetico', now())");
			s.execute(
					"INSERT INTO equipe.evento_da_assinatura (assinatura_id, cliente_id, de, para, origem, em) VALUES (1, 1, 'ativa', 'ativa', 'equipe', now())");
		}
	}

	private static List<String> linhas(String sql) throws SQLException {
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			var lista = new ArrayList<String>();
			while (rs.next()) {
				lista.add(rs.getString(1));
			}
			return lista;
		}
	}

	private static void naCamada(String sql) throws SQLException {
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(sql);
		}
	}

	@Test
	void caa1_as_quatro_tabelas_novas_tem_rls_ligada_e_forcada_e_so_a_politica_da_camada_e_nenhuma_em_public() throws SQLException {
		assertThat(linhas(
				"SELECT c.relname || ':' || c.relrowsecurity || ':' || c.relforcerowsecurity || ':' || (SELECT string_agg(p.polname, ',') FROM pg_policy p WHERE p.polrelid = c.oid) "
						+ "FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'equipe' AND c.relname IN ('preco_do_plano', 'condicao_comercial', "
						+ "'evento_da_assinatura', 'evento_asaas') ORDER BY c.relname"))
				.containsExactly("condicao_comercial:true:true:camada_da_equipe",
						"evento_asaas:true:true:camada_da_equipe", "evento_da_assinatura:true:true:camada_da_equipe",
						"preco_do_plano:true:true:camada_da_equipe");
		assertThat(linhas(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename IN ('preco_do_plano', 'condicao_comercial', 'evento_da_assinatura', 'evento_asaas')"))
				.isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"UPDATE equipe.preco_do_plano SET motivo = 'adulterado'", "DELETE FROM equipe.preco_do_plano",
			"UPDATE equipe.evento_da_assinatura SET motivo = 'adulterado'",
			"DELETE FROM equipe.evento_da_assinatura", "DELETE FROM equipe.condicao_comercial", "DELETE FROM equipe.assinatura",
			"DELETE FROM equipe.pagamento"})
	void caa1_a_aplicacao_nao_altera_nem_apaga_onde_o_historico_nao_se_corrige(String comando) throws SQLException {
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			assertThatThrownBy(() -> s.execute(comando)).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
		}
	}

	@Test
	void caa1_a_condicao_pode_ser_encerrada_pelo_update_e_a_caixa_do_webhook_pode_ser_apagada_pelo_expurgo() throws SQLException {
		naCamada("UPDATE equipe.condicao_comercial SET encerrada_em = now(), motivo_do_encerramento = 'acabou' WHERE id = 1");
		naCamada(
				"INSERT INTO equipe.evento_asaas (asaas_evento_id, tipo, tentativa_em, recebido_em) VALUES ('evt_teste_db', 'PAYMENT_RECEIVED', now(), now())");
		naCamada("DELETE FROM equipe.evento_asaas WHERE asaas_evento_id = 'evt_teste_db'");
	}

	@Test
	void caa1_uma_conexao_de_cliente_le_zero_linhas_das_tabelas_da_cobranca() throws SQLException {
		for (String tabela : List.of("preco_do_plano", "condicao_comercial", "evento_da_assinatura", "evento_asaas", "assinatura", "pagamento")) {
			try (Connection c = banco.comoAppDoCliente(1).getConnection(); Statement s = c.createStatement();
					ResultSet rs = s.executeQuery("SELECT count(*) FROM equipe." + tabela)) {
				rs.next();
				assertThat(rs.getLong(1)).as(tabela).isZero();
			}
		}
	}

	@Test
	void caa1_a_semente_tem_os_dois_planos_e_as_quatro_versoes_de_preco_com_marcenaria_inativa() throws SQLException {
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery(
						"SELECT p.codigo || ':' || p.ativo || ':' || x.periodicidade || ':' || x.valor_centavos || ':' || x.motivo FROM equipe.preco_do_plano x "
								+ "JOIN equipe.plano p ON p.id = x.plano_id WHERE x.criado_por IS NULL ORDER BY p.codigo, x.periodicidade")) {
			var semente = new ArrayList<String>();
			while (rs.next()) {
				semente.add(rs.getString(1));
			}
			assertThat(semente).containsExactly("estetica-essencial:true:anual:267300:preço de lançamento (playbook de 22/11)",
					"estetica-essencial:true:mensal:29700:preço de lançamento (playbook de 22/11)",
					"marcenaria-essencial:false:anual:357300:preço de lançamento (playbook de 22/11)",
					"marcenaria-essencial:false:mensal:39700:preço de lançamento (playbook de 22/11)");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"''", "'  '", "'ab'"})
	void caa1_condicao_sem_motivo_ou_com_motivo_curto_e_recusada(String motivo) {
		assertThatThrownBy(() -> naCamada("INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) "
				+ "VALUES (1, 1, 'desconto_valor', 100, current_date, " + motivo + ", now())")).isInstanceOf(SQLException.class).hasMessageContaining("check");
	}

	@Test
	void caa1_o_motivo_de_3_e_de_500_caracteres_passa_e_o_de_501_nao() throws SQLException {
		naCamada(
				"INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) VALUES (2, 2, 'desconto_valor', 100, current_date, 'abc', now())");
		naCamada(
				"INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) VALUES (2, 2, 'cortesia', NULL, current_date, '"
						+ "x".repeat(500) + "', now())");
		assertThatThrownBy(() -> naCamada(
				"INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) VALUES (2, 2, 'cortesia', NULL, "
						+ "current_date, '" + "x".repeat(501) + "', now())"))
				.isInstanceOf(SQLException.class).hasMessageContaining("check");
	}

	@Test
	void a_condicao_do_cliente_x_nao_se_liga_a_assinatura_do_cliente_y_e_o_valor_e_o_tipo_se_conferem() {
		assertThatThrownBy(() -> naCamada("INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) "
				+ "VALUES (1, 2, 'desconto_valor', 100, current_date, 'cruzada', now())")).isInstanceOf(SQLException.class).hasMessageContaining("foreign key");
		for (String ruim : List.of("'desconto_percentual', 0", "'desconto_percentual', 10000", "'desconto_valor', NULL", "'desconto_valor', 0", "'cortesia', 5",
				"'teste_estendido', NULL",
				"'voucher', 5")) {
			assertThatThrownBy(() -> naCamada(
					"INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, motivo, criado_em) VALUES (1, 1, " + ruim
							+ ", current_date, 'abc', now())"))
					.as(ruim).isInstanceOf(SQLException.class);
		}
	}

	@Test
	void as_funcoes_novas_so_respondem_na_camada_ou_ao_proprio_cliente() throws SQLException {
		try (Connection c = banco.comoAppDoCliente(2).getConnection(); Statement s = c.createStatement()) {
			try (ResultSet rs = s.executeQuery("SELECT equipe.fatos_da_cobranca(2) IS NOT NULL, equipe.fatos_da_cobranca(1) IS NULL")) {
				rs.next();
				assertThat(rs.getBoolean(1)).as("a própria cobrança").isTrue();
				assertThat(rs.getBoolean(2)).as("a de outro cliente: nada").isTrue();
			}
			try (ResultSet rs = s.executeQuery("SELECT equipe.mudar_situacao_da_cobranca(2, 'ativo', 'suspenso')")) {
				rs.next();
				assertThat(rs.getBoolean(1)).as("fora da camada, nada muda").isFalse();
			}
		}
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT equipe.fatos_da_cobranca(1) IS NULL")) {
			rs.next();
			assertThat(rs.getBoolean(1)).as("sem cliente e sem camada: nada").isTrue();
		}
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			try (ResultSet rs = s.executeQuery("SELECT equipe.fatos_da_cobranca(1) IS NOT NULL")) {
				rs.next();
				assertThat(rs.getBoolean(1)).isTrue();
			}
			for (String par : List.of("'ativo', 'encerrado'", "'pendente', 'ativo'", "'ativo', 'ativo'")) {
				try (ResultSet rs = s.executeQuery("SELECT equipe.mudar_situacao_da_cobranca(1, " + par + ")")) {
					rs.next();
					assertThat(rs.getBoolean(1)).as(par).isFalse();
				}
			}
		}
	}
}
