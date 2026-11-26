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
 * A volta de 7 para 6 (spec F3, F3a, D18, CAF3.14): a V7 só acrescenta duas funções SECURITY DEFINER do papel resolvedor (o percurso dos clientes e as
 * instâncias do webhook); nenhuma tabela, política ou coluna muda. A imagem da F2b (label 6) roda igual sobre um banco na V7: o Flyway dela ignora a V7
 * aplicada, a conferência do isolamento que ela roda na subida aceita o schema, a aplicação lê e grava e as funções de resolução da V6 seguem certas.
 */
class VoltaDaV7ParaV6Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v7_ja_aplicada_e_nao_acha_o_schema_estranho() {
		var banco = PostgresDeTeste.migrado();
		var aplicadas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("6")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(aplicadas.migrate().migrationsExecuted).as("nada a aplicar: a 7 é de versão futura para quem só conhece até a 6").isZero();
		aplicadas.validate();
		assertThat(aplicadas.info().current().getVersion().getVersion()).as("a V7 segue aplicada, e a V12 também (a F4a e a F4b)").isEqualTo("12");
		assertThat(aplicadas.info().current().getVersion().getVersion()).as("a V7 segue aplicada, e a V13 também (a VR)").isEqualTo("13");
	}

	@Test
	void a_conferencia_do_isolamento_e_a_aplicacao_da_f2b_aceitam_o_banco_na_v7() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			// a conferência que a imagem da F2b roda na subida (esta é a mesma classe: a F3a não a alterou)
			new ConferenciaDoIsolamento(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			// e a aplicação grava e lê, e a resolução da V6 segue certa, sem usar nada da V7
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('f2b-sobre-v7', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'f2b-sobre-v7'").query(Long.class).single()).isEqualTo(1L);
				assertThat(jdbc.sql("SELECT cliente_da_instancia('nao-existe') IS NULL").query(Boolean.class).single()).isTrue();
			});
		}
		finally {
			pool.close();
		}
		// nada da V7 muda tabela, política nem coluna: as tabelas de negócio (27 e as 2 da F3b) continuam com RLS forçado e uma política
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(rs.getLong(2)).isEqualTo(33);
		}
	}
}
