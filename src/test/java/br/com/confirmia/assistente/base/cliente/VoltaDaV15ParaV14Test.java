package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * A volta de 15 para 14 (spec "Atendimento que vende", fatia VE): a V15 só acrescenta três colunas nullable em {@code atendimento_config}. A imagem
 * anterior (rótulo 14, a da C1) sobe sobre o banco na V15, lê a config com as colunas que conhece e grava como sempre; as colunas novas ficam como estão. Não há script de volta; a
 * tabela de compatibilidade do {@code atualizar-java.sh} diz {@code 15) echo 14}.
 */
class VoltaDaV15ParaV14Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v15_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("14")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 15 é de versão futura para quem só conhece até a 14").isZero();
		anterior.validate();
<<<<<<< HEAD
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V15 segue aplicada, e a V16, a V18 e a V19 também (a VP, o suporte, a P2, a R1, a C3, a P3, a P4 e a S4)")
				.isEqualTo("25");
=======
<<<<<<< HEAD
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V15 segue aplicada, e a V16, a V18 e a V19 também (a VP, o suporte, a P2, a R1, a C3, a P3 e a P4)")
				.isEqualTo("24");
=======
<<<<<<< HEAD
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V15 segue aplicada, e a V16, a V18 e a V19 também (a VP, o suporte, a P2, a R1, a C3 e a P3)")
				.isEqualTo("23");
=======
		assertThat(anterior.info().current().getVersion().getVersion())
				.as("a V15 segue aplicada, e a V16, a V18 e a V19 também (a VP, o suporte, a P2, a R1 e a C3)")
				.isEqualTo("22");
>>>>>>> origin/spec-c3-formulario-ativacao
>>>>>>> origin/spec-p3-plano-e-ajuda
>>>>>>> origin/spec-p4-equipe-da-clinica
	}

	@Test
	void a_conferencia_da_imagem_anterior_e_a_aplicacao_dela_aceitam_o_banco_na_v15() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				// a imagem anterior lê a config só pelas colunas que conhece e grava sem as novas (nullable)
				jdbc.sql("SELECT numero_id, modo, agente_id, ia_instrucoes, ia_base, ia_modelo, papel, mensagem_transferencia FROM atendimento_config").query()
						.listOfRows();
				assertThat(jdbc.sql("UPDATE atendimento_config SET ia_instrucoes = 'v14-sobre-v15', atualizado_em = now()").update()).isPositive();
				assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE ia_instrucoes = 'v14-sobre-v15' AND nicho IS NULL AND nicho_versao IS NULL "
						+ "AND nicho_aplicado_em IS NULL").query(Long.class).single()).isPositive();
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("nenhuma tabela nova: as 39 de negócio seguem com RLS forçado").isEqualTo(rs.getLong(2)).isEqualTo(39);
		}
	}
}
