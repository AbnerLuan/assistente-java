package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * O modelo comercial na camada da equipe (spec F4, F4b, D15, CAF4.23): conta, plano, assinatura e pagamento existem no schema {@code equipe} (nunca em
 * {@code public}), com a política da camada; a aplicação não apaga; o pagamento de assinatura de outro cliente é recusado pela chave composta; {@code forma = 'manual'}
 * sem motivo ou sem membro é recusada; duas assinaturas não canceladas do mesmo cliente são recusadas.
 */
class ModeloComercialNoBancoTest {

	private static Banco banco;

	@BeforeAll
	static void semear() throws SQLException {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('ana', 'Ana', 'x', 'equipe', now(), now())");
			s.execute("INSERT INTO equipe.plano (codigo, nome, preco_mensal_centavos, preco_anual_centavos) VALUES ('basico', 'Plano básico', 9900, 99000)");
			s.execute("INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, asaas_cliente_id, criado_em, atualizado_em) "
					+ "VALUES (1, 'A Ltda', '00.000.000/0001-00', 'a@exemplo.test', 'cus_a', now(), now())");
			s.execute("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) "
					+ "VALUES (1, 1, 'mensal', 'ativa', now(), now())");
		}
	}

	private static void naCamada(String sql) throws SQLException {
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			s.execute(sql);
		}
	}

	@Test
	void caf4_23_as_quatro_tabelas_existem_na_camada_com_a_politica_e_sem_tenant_id() throws SQLException {
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT string_agg(c.relname || ':' || c.relrowsecurity || ':' || c.relforcerowsecurity || ':' || "
						+ "(SELECT string_agg(p.polname, ',') FROM pg_policy p WHERE p.polrelid = c.oid), ' ' ORDER BY c.relname) FROM pg_class c "
						+ "JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'equipe' AND c.relname IN ('conta', 'plano', 'assinatura', 'pagamento')")) {
			rs.next();
			assertThat(rs.getString(1)).isEqualTo("assinatura:true:true:camada_da_equipe conta:true:true:camada_da_equipe "
					+ "pagamento:true:true:camada_da_equipe plano:true:true:camada_da_equipe");
		}
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT count(*) FROM information_schema.columns WHERE table_schema = 'equipe' AND column_name = 'tenant_id'")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery(
						"SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tablename IN ('conta', 'plano', 'assinatura', 'pagamento', 'acesso', 'membro')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("nada do modelo comercial em public (a conferência da imagem anterior não o veria)").isZero();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"conta", "plano", "assinatura", "pagamento", "acesso"})
	void caf4_23_a_aplicacao_nao_apaga_o_historico(String tabela) throws SQLException {
		try (Connection c = banco.comoAppNaCamada().getConnection(); Statement s = c.createStatement()) {
			assertThatThrownBy(() -> s.execute("DELETE FROM equipe." + tabela)).isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
		}
	}

	@Test
	void caf4_23_pagamento_de_assinatura_de_outro_cliente_e_recusado_pela_chave_composta() throws SQLException {
		// a assinatura 1 é do cliente 1: um pagamento do cliente 2 apontando para ela não passa
		assertThatThrownBy(() -> naCamada("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, criado_em) "
				+ "VALUES (1, 2, 9900, 'pix', 'pendente', current_date, now())")).isInstanceOf(SQLException.class).hasMessageContaining("foreign key");
		naCamada("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, criado_em) "
				+ "VALUES (1, 1, 9900, 'pix', 'pendente', current_date, now())");
	}

	@Test
	void caf4_23_forma_manual_exige_motivo_e_membro() throws SQLException {
		String base = "INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, baixa_manual_motivo, baixa_manual_por, criado_em) VALUES (1, 1, 100, 'manual', 'pago', current_date, ";
		assertThatThrownBy(() -> naCamada(base + "NULL, NULL, now())")).isInstanceOf(SQLException.class).hasMessageContaining("check");
		assertThatThrownBy(() -> naCamada(base + "'dinheiro na mão', NULL, now())")).isInstanceOf(SQLException.class).hasMessageContaining("check");
		assertThatThrownBy(() -> naCamada(base + "NULL, 1, now())")).isInstanceOf(SQLException.class).hasMessageContaining("check");
		assertThatThrownBy(() -> naCamada(base + "'  ', 1, now())")).isInstanceOf(SQLException.class).hasMessageContaining("check");
		naCamada(base + "'dinheiro na mão', 1, now())");
	}

	@Test
	void caf4_23_valor_zero_ou_negativo_e_recusado() {
		assertThatThrownBy(() -> naCamada("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, criado_em) "
				+ "VALUES (1, 1, 0, 'pix', 'pendente', current_date, now())")).isInstanceOf(SQLException.class).hasMessageContaining("check");
	}

	@Test
	void caf4_23_duas_assinaturas_nao_canceladas_do_mesmo_cliente_sao_recusadas() throws SQLException {
		assertThatThrownBy(() -> naCamada("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) "
				+ "VALUES (1, 1, 'anual', 'teste', now(), now())")).isInstanceOf(SQLException.class).hasMessageContaining("assinatura_uma_viva_por_cliente");
		// cancelada não conta, e o cliente 2 tem a dele
		naCamada(
				"INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) VALUES (1, 1, 'anual', 'cancelada', now(), now())");
		naCamada(
				"INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) VALUES (2, 1, 'mensal', 'teste', now(), now())");
	}

	@Test
	void caf4_23_os_estados_e_formas_fora_da_lista_sao_recusados_e_os_codigos_do_asaas_sao_unicos() {
		assertThatThrownBy(() -> naCamada("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) "
				+ "VALUES (2, 1, 'mensal', 'inventado', now(), now())")).isInstanceOf(SQLException.class).hasMessageContaining("check");
		assertThatThrownBy(() -> naCamada("INSERT INTO equipe.plano (codigo, nome, preco_mensal_centavos) VALUES ('basico', 'Repetido', 1)"))
				.isInstanceOf(SQLException.class).hasMessageContaining("unique");
		assertThatThrownBy(
				() -> naCamada("INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, asaas_cliente_id, criado_em, atualizado_em) "
						+ "VALUES (2, 'B', '1', 'b@x.test', 'cus_a', now(), now())"))
				.isInstanceOf(SQLException.class).hasMessageContaining("unique");
	}

	@Test
	void caf4_23_a_aplicacao_fora_da_camada_nao_le_nem_grava_o_modelo_comercial() throws SQLException {
		for (var fonte : java.util.List.of(banco.comoAppDoCliente(1), banco.comoAppSemCliente())) {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
				for (String tabela : java.util.List.of("conta", "plano", "assinatura", "pagamento")) {
					try (ResultSet rs = s.executeQuery("SELECT count(*) FROM equipe." + tabela)) {
						rs.next();
						assertThat(rs.getLong(1)).as(tabela).isZero();
					}
				}
				assertThatThrownBy(() -> s.execute("INSERT INTO equipe.plano (codigo, nome, preco_mensal_centavos) VALUES ('x', 'x', 1)"))
						.isInstanceOf(SQLException.class).hasMessageContaining("row-level security");
			}
		}
	}
}
