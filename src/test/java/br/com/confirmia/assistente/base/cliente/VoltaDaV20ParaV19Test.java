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
 * A volta de 20 para 19 (spec P, P2): a V20 acrescenta uma tabela de negócio com tenant_id, RLS e política padrão e troca
 * as permissões gravadas dos responsáveis. A imagem anterior (rótulo 19) sobe sobre o banco na V20: o Flyway dela ignora a migração futura, a conferência do isolamento a aceita
 * (a tabela nova tem a regra) e ela lê e grava como sempre. Não há script de volta.
 */
class VoltaDaV20ParaV19Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v20_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("19").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 20 é de versão futura para quem só conhece até a 19").isZero();
		anterior.validate();
<<<<<<< HEAD
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V20 segue aplicada, e a V21, a V22, a V23, a V24 e a V25 também (R1, C3, P3 e P4)").isEqualTo("25");
=======
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V20 segue aplicada, e a V21, a V22, a V23 e a V24 também (R1, C3 e P3)")
				.isEqualTo("24");
>>>>>>> origin/spec-p4-equipe-da-clinica
	}

	@Test
	void a_conferencia_do_isolamento_e_a_aplicacao_aceitam_o_banco_na_v20_e_a_tabela_nova_tem_rls_forcado() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('p2-sobre-v20', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'p2-sobre-v20'").query(Long.class).single()).isEqualTo(1L);
				// a tabela nova é do cliente do contexto e a aplicação grava nela
				jdbc.sql("INSERT INTO painel_do_cliente (instrucoes_revisadas_em, atualizado_em) VALUES (now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM painel_do_cliente").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("toda tabela de negócio, a nova da V20 inclusive, com RLS forçado").isEqualTo(rs.getLong(2)).isEqualTo(39);
		}
	}
}
