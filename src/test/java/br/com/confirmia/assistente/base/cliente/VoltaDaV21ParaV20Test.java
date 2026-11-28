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
 * CAR.19 (spec R, R1): a volta de 21 para a 20. A V21 só acrescenta uma tabela com tenant_id, RLS e a política padrão ({@code relatorio_emitido}); a imagem anterior
 * sobe sobre o banco na V21 sem aplicar nada e valida. O elo {@code 21) echo 20} está no {@code atualizar-java.sh} e o rótulo da imagem é 21. A imagem anterior (rótulo 20) conhece até a V20.
 */
class VoltaDaV21ParaV20Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v21_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 21)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 21 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion())
				.as("a V21 segue aplicada, a V22, a V23, a V24, a V25, a V26 e a V27 também (C3, P3, P4, S4 R3 e J)").isEqualTo("27");
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v21_e_a_nova_tabela_tem_rls_forcado() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('r1-sobre-v21', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'r1-sobre-v21'").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql(
						"INSERT INTO relatorio_emitido (tipo, desde, ate, conteudo, versao_do_calculo, emitido_em, emitido_por) VALUES ('periodo', '2026-10-01', '2026-10-07', '{}'::jsonb, 1, now(), 'sistema')")
						.update();
				assertThat(jdbc.sql("SELECT count(*) FROM relatorio_emitido").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("toda tabela de negócio, a nova da V21 inclusive, com RLS forçado").isEqualTo(rs.getLong(2)).isEqualTo(42);
		}
	}

	@Test
	void a_v21_so_acrescenta_e_o_deploy_conhece_o_elo_21_para_20() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V21__relatorio_emitido.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \t]*ALTER[ \t]+TABLE[ \t]+(?!relatorio_emitido)")
				.doesNotContainPattern("(?im)^[ \t]*(DROP|TRUNCATE|DELETE)\b");
		assertThat(Files.readString(Path.of("Dockerfile"))).containsPattern("(?m)^LABEL br\\.com\\.confirmia\\.flyway=\"(2[1-9]|[3-9][0-9])\"");
		assertThat(Files.readString(Path.of("deploy/vps/atualizar-java.sh"))).containsPattern("(?m)^[ \t]*21[)] echo 20 ;;");
	}
}
