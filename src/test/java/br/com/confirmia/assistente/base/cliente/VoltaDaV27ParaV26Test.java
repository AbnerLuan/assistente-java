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
 * CAJ.23 (spec J): a volta de 27 para a 26. A V27 só acrescenta três tabelas ({@code aviso_juridico} e {@code registro_de_acesso} com tenant_id, RLS e a política padrão;
 * {@code equipe.registro_de_acesso_do_membro} com a política da camada); a imagem anterior sobe sobre o banco na V27 sem aplicar nada e valida. O elo {@code 27) echo 26} está
 * no {@code atualizar-java.sh} e o rótulo da imagem é 27. A imagem anterior conhece até a última migração anterior à 27.
 */
class VoltaDaV27ParaV26Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v27_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 27)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 27 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V27 segue aplicada").isEqualTo("27");
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v27_e_as_tabelas_novas_tem_rls_forcado() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('j-sobre-v27', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'j-sobre-v27'").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql("INSERT INTO aviso_juridico (chave, reservado_em) VALUES ('fim-do-teste', now())").update();
				jdbc.sql("INSERT INTO registro_de_acesso (usuario_id, login, ip, momento) VALUES (7, 'a@exemplo.test', '203.0.113.1', now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM aviso_juridico").query(Long.class).single()).isEqualTo(1L);
				assertThat(jdbc.sql("SELECT count(*) FROM registro_de_acesso").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace IN ('public'::regnamespace, 'equipe'::regnamespace) AND relkind = 'r' AND relname IN ('aviso_juridico', 'registro_de_acesso', "
						+ "'registro_de_acesso_do_membro')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("as três tabelas novas da V27 com RLS forçado").isEqualTo(rs.getLong(2)).isEqualTo(3);
		}
	}

	@Test
	void a_v27_so_acrescenta_e_o_deploy_conhece_o_elo_27_para_26() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V27__aviso_juridico.sql"));
		assertThat(sql)
				.doesNotContainPattern(
						"(?im)^[ \t]*ALTER[ \t]+TABLE[ \t]+(?!(equipe[.])?(aviso_juridico|registro_de_acesso|registro_de_acesso_do_membro)[ \t])")
				.doesNotContainPattern("(?im)^[ \t]*(DROP|TRUNCATE|DELETE)\b");
		assertThat(Files.readString(Path.of("Dockerfile"))).contains("LABEL br.com.confirmia.flyway=\"27\"");
		assertThat(Files.readString(Path.of("deploy/vps/atualizar-java.sh"))).containsPattern("(?m)^[ \t]*27[)] echo 26 ;;");
	}
}
