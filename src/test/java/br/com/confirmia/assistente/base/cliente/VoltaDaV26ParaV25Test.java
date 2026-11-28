package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * CAR.19 (spec R, R3): a volta de 26 para a 25. A V26 só acrescenta uma tabela com tenant_id, RLS e a política padrão ({@code relatorio_config}); a imagem anterior
 * sobe sobre o banco na V26 sem aplicar nada e valida. O elo {@code 26) echo 25} está no {@code atualizar-java.sh} e o rótulo da imagem é 26. A V22 a V25 são de outras frentes
 * (C3, P3, P4, S3 e S4) e ainda não estão nesta branch: o alvo da imagem anterior é a maior migração abaixo da 26 que existe (integração: com elas, a 25).
 */
class VoltaDaV26ParaV25Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v26_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 26)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 26 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V26 segue aplicada, e a V27 também (J)").isEqualTo("27");
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v26_e_a_nova_tabela_tem_rls_forcado() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('r3-sobre-v26', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'r3-sobre-v26'").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql(
						"INSERT INTO relatorio_config (valor_medio_centavos, atualizado_em, atualizado_por) VALUES (35000, now(), 'usuario:1')")
						.update();
				assertThat(jdbc.sql("SELECT count(*) FROM relatorio_config").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("toda tabela de negócio, a nova da V26 inclusive, com RLS forçado").isEqualTo(rs.getLong(2)).isEqualTo(42);
		}
	}

	@Test
	void a_v26_so_acrescenta_e_o_deploy_conhece_o_elo_26_para_25() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V26__relatorio_config.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \t]*ALTER[ \t]+TABLE[ \t]+(?!relatorio_config)")
				.doesNotContainPattern("(?im)^[ \t]*(DROP|TRUNCATE|DELETE)\b");
		assertThat(Files.readString(Path.of("Dockerfile"))).containsPattern("(?m)^LABEL br\\.com\\.confirmia\\.flyway=\"(2[6-9]|[3-9][0-9])\"");
		assertThat(Files.readString(Path.of("deploy/vps/atualizar-java.sh"))).containsPattern("(?m)^[ \t]*26[)] echo 25 ;;");
	}
}
