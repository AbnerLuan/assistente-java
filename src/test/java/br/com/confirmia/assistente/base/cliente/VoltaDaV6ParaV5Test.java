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
 * A volta de 6 para 5 (spec F2, F2b): a V6 só acrescenta as funções de resolução do cliente e as permissões do papel novo; nenhuma tabela, política ou
 * coluna muda. Por isso a imagem da F2a (V5) roda igual sobre um banco na V6, e o {@code atualizar-java.sh} trata o banco na 6 como na 5 (sem script
 * de volta). Aqui: o Flyway da imagem anterior (só até a V5) ignora a V6 aplicada, o schema que ela confere (a conferência da subida da F2a) continua
 * aceito, e a aplicação lê e grava como na V5.
 */
class VoltaDaV6ParaV5Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v6_ja_aplicada_e_nao_acha_o_schema_estranho() {
		var banco = PostgresDeTeste.migrado();
		var aplicadas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("5")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(aplicadas.migrate().migrationsExecuted).as("nada a aplicar: a 6 e a 7 são de versão futura para quem só conhece até a 5").isZero();
		aplicadas.validate();
		assertThat(aplicadas.info().current().getVersion().getVersion()).as("a V6 e a V7 seguem aplicadas, e a V12 também (a F4a e a F4b)").isEqualTo("12");
		assertThat(aplicadas.info().current().getVersion().getVersion()).as("a V6 e a V7 seguem aplicadas, e a V13 também (a VR)").isEqualTo("13");
	}

	@Test
	void a_conferencia_do_isolamento_e_a_aplicacao_da_f2a_aceitam_o_banco_na_v6() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			// a conferência que a imagem da F2a roda na subida (esta é a mesma classe: a F2b não a alterou)
			new ConferenciaDoIsolamento(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			// e a aplicação grava e lê, sem usar nada da V6, como na V5
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('f2a-sobre-v6', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'f2a-sobre-v6'").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
		// nada da V6 muda tabela, política nem coluna: as 27 tabelas continuam com RLS forçado e uma política
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(rs.getLong(2)).isEqualTo(33);
		}
	}
}
