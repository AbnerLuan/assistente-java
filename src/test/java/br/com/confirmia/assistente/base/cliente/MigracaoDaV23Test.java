package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec P, P3, D15 (a migração é a V23, reservada no lugar da V22): a V23 só acrescenta quatro colunas anuláveis (nome de exibição e o logo com tipo e hash) a {@code painel_do_cliente}. Um
 * banco na V20 com a linha de um cliente a recebe sem perder nada; o banco recusa SVG, logo sem tipo ou hash, acima de 256 KiB e nome acima de 60; a aplicação continua sem {@code DELETE}.
 *
 */
class MigracaoDaV23Test {

	private static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void executar(DataSource fonte, String... comandos) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void d15_a_linha_da_v20_sobrevive_e_as_colunas_novas_nascem_nulas() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "22");
		executar(banco.comoSuperusuario(), "INSERT INTO painel_do_cliente (tenant_id, instrucoes_revisadas_em) VALUES (1, '2026-10-01T10:00:00')");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP))
				.as("a V23, a V24, a V25, a V26, a V27, a V28, a V29 , a V30, a V31, a V32, a V33 (D) a V34 (I1), a V35 (G3), a V36 (I3) a V37 (M) , a V38 (I2c), a V39 (O5), a V40 (O6) e a V41 (O7) são as novas sobre a V22")
				.isEqualTo(UltimaMigracao.TOTAL - 22);

		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 1 AND instrucoes_revisadas_em IS NOT NULL")).isEqualTo("1");
		assertThat(um(s, "SELECT count(*) FROM painel_do_cliente WHERE nome_exibicao IS NULL AND logo IS NULL AND logo_tipo IS NULL AND logo_sha256 IS NULL"))
				.isEqualTo("1");
		assertThat(um(s, "SELECT string_agg(column_name || ':' || data_type, ',' ORDER BY column_name) FROM information_schema.columns "
				+ "WHERE table_name = 'painel_do_cliente' AND column_name IN ('nome_exibicao', 'logo', 'logo_tipo', 'logo_sha256')"))
				.isEqualTo("logo:bytea,logo_sha256:text,logo_tipo:text,nome_exibicao:text");
		assertThat(um(s, "SELECT count(*) FROM information_schema.columns WHERE table_name = 'painel_do_cliente' AND is_nullable = 'NO' AND column_name NOT IN "
				+ "('tenant_id', 'atualizado_em', 'tema')"))
				.as("as colunas novas da V23 são anuláveis: a imagem anterior segue lendo a tabela (o tema, da V30, é NOT NULL com padrão)").isEqualTo("0");
	}

	@Test
	void d15_o_banco_recusa_svg_logo_incompleto_logo_grande_e_nome_comprido() {
		var banco = PostgresDeTeste.vazio();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		for (String ruim : new String[]{
				"INSERT INTO painel_do_cliente (tenant_id, logo, logo_tipo, logo_sha256) VALUES (1, decode('3c737667', 'hex'), 'image/svg+xml', repeat('a', 64))",
				"INSERT INTO painel_do_cliente (tenant_id, logo, logo_tipo) VALUES (1, decode('89504e47', 'hex'), 'image/png')",
				"INSERT INTO painel_do_cliente (tenant_id, logo_tipo, logo_sha256) VALUES (1, 'image/png', repeat('a', 64))",
				"INSERT INTO painel_do_cliente (tenant_id, logo, logo_tipo, logo_sha256) VALUES (1, decode('89504e47', 'hex'), 'image/png', 'nao-e-hash')",
				"INSERT INTO painel_do_cliente (tenant_id, logo, logo_tipo, logo_sha256) VALUES (1, decode(repeat('00', 262145), 'hex'), 'image/png', repeat('a', 64))",
				"INSERT INTO painel_do_cliente (tenant_id, nome_exibicao) VALUES (1, repeat('a', 61))",
				"INSERT INTO painel_do_cliente (tenant_id, nome_exibicao) VALUES (1, '')"}) {
			assertThatThrownBy(() -> executar(s, ruim)).as(ruim).isInstanceOf(IllegalStateException.class);
		}
		assertThat(um(s, "SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
		executar(s,
				"INSERT INTO painel_do_cliente (tenant_id, logo, logo_tipo, logo_sha256, nome_exibicao) VALUES (1, decode(repeat('00', 262144), 'hex'), 'image/webp', repeat('b', 64), repeat('a', 60))");
		assertThat(um(s, "SELECT count(*) FROM painel_do_cliente")).as("o limite exato passa").isEqualTo("1");
	}

	@Test
	void d15_a_aplicacao_continua_com_select_insert_e_update_e_sem_delete() {
		var banco = PostgresDeTeste.vazio();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		for (String privilegio : new String[]{"SELECT", "INSERT", "UPDATE"}) {
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'painel_do_cliente', '" + privilegio + "')")).as(privilegio)
					.isEqualTo("t");
		}
		assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'painel_do_cliente', 'DELETE')")).isEqualTo("f");
		assertThat(um(s, "SELECT relrowsecurity::text || relforcerowsecurity::text FROM pg_class WHERE relname = 'painel_do_cliente'")).isEqualTo("truetrue");
	}
}
