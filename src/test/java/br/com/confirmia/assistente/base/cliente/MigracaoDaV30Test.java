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
 * CAT.7 (spec T, D2): a V30 só acrescenta {@code tema} (texto, NOT NULL, padrão {@code deu-retorno}, só os três valores prontos) a {@code painel_do_cliente}. A linha de um cliente que já
 * tinha nome e logo a recebe sem perder nada e ganha o padrão; o banco recusa tema fora da lista e nulo; o INSERT da imagem anterior, sem a coluna, recebe o padrão.
 */
class MigracaoDaV30Test {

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
	void cat7_a_linha_da_v29_sobrevive_e_ganha_o_tema_padrao() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "29");
		executar(banco.comoSuperusuario(), "INSERT INTO painel_do_cliente (tenant_id, nome_exibicao) VALUES (1, 'Clinica Sintetica')");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP))
				.as("a V30, a V31 (convite da equipe), a V32, a V33 (D) a V34 (I1), a V35 (G3), a V36 (I3) a V37 (M) , a V38 (I2c), a V39 (O5), a V40 (O6) e a V41 (O7) (que não mexem na tabela do tema) são novas sobre a V29")
				.isEqualTo(UltimaMigracao.TOTAL - 29);

		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success")).isEqualTo(UltimaMigracao.VERSAO);
		assertThat(um(s, "SELECT nome_exibicao || '/' || tema FROM painel_do_cliente WHERE tenant_id = 1")).isEqualTo("Clinica Sintetica/deu-retorno");
		assertThat(um(s,
				"SELECT data_type || ':' || is_nullable || ':' || column_default FROM information_schema.columns WHERE table_name = 'painel_do_cliente' AND column_name = 'tema'"))
				.startsWith("text:NO:'deu-retorno'");
	}

	@Test
	void cat7_o_insert_da_imagem_anterior_sem_a_coluna_recebe_o_padrao() {
		var banco = PostgresDeTeste.vazio();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		executar(s, "INSERT INTO painel_do_cliente (tenant_id, instrucoes_revisadas_em, atualizado_em) VALUES (1, now(), now())");
		assertThat(um(s, "SELECT tema FROM painel_do_cliente WHERE tenant_id = 1")).isEqualTo("deu-retorno");
	}

	@Test
	void cat7_o_banco_recusa_tema_fora_da_lista_e_nulo_e_aceita_os_tres() {
		var banco = PostgresDeTeste.vazio();
		SchemaDoPostgres.aplicar(banco.comoDonoSemCliente(), PostgresDeTeste.APP);
		var s = banco.comoSuperusuario();
		for (String ruim : new String[]{"'azul'", "'Deu-Retorno'", "''", "'deu-retorno '", "NULL"}) {
			assertThatThrownBy(() -> executar(s, "INSERT INTO painel_do_cliente (tenant_id, tema) VALUES (1, " + ruim + ")")).as(ruim)
					.isInstanceOf(IllegalStateException.class);
		}
		assertThat(um(s, "SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
		executar(s, "INSERT INTO painel_do_cliente (tenant_id, tema) VALUES (1, 'deu-retorno-escuro')");
		for (String bom : new String[]{"otimiza", "deu-retorno"}) {
			executar(s, "UPDATE painel_do_cliente SET tema = '" + bom + "' WHERE tenant_id = 1");
			assertThat(um(s, "SELECT tema FROM painel_do_cliente WHERE tenant_id = 1")).isEqualTo(bom);
		}
		assertThatThrownBy(() -> executar(s, "UPDATE painel_do_cliente SET tema = 'roxo' WHERE tenant_id = 1")).isInstanceOf(IllegalStateException.class);
	}
}
