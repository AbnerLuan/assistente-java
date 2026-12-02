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
 * A volta de 10 para 9 (spec F4, F4a, D8, CAF4.14): a V10 só acrescenta (um schema, uma tabela, funções e gatilhos); nenhuma tabela, política ou coluna de
 * {@code public} muda. A imagem anterior (a conferência dela, copiada, só olha {@code public}) sobe sobre o banco na V10, lê e grava, e o gatilho do login único
 * não atrapalha o que ela faz com usuários de logins diferentes dos da equipe. O que a volta exige a mais é a ADMIN_PASSWORD no .env, que depois da spec X só uma imagem abaixo da V10 lê (o
 * {@code atualizar-java.sh} recusa sem ela: {@code deploy/tests/test_flyway_no_rollback.py}).
 */
class VoltaDaV10ParaV9Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v10_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("7")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 10 é de versão futura para quem só conhece até a 7").isZero();
		anterior.validate();
		assertThat(Integer.parseInt(anterior.info().current().getVersion().getVersion())).isGreaterThanOrEqualTo(10);
	}

	@Test
	void a_conferencia_da_imagem_anterior_e_a_aplicacao_dela_aceitam_o_banco_na_v10() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			// a conferência que a imagem anterior roda na subida: só o schema public, que a V10 não mudou
			new ConferenciaDaImagemAnteriorDaV10(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			// e a de agora também aceita
			new ConferenciaDoIsolamento(jdbc).conferir();
			// a aplicação anterior grava e lê como sempre, inclusive um usuário do painel (o gatilho só recusa o login de um membro da equipe)
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('f3-sobre-v10', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'f3-sobre-v10'").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em) VALUES ('ana.volta', 'Ana', 'x', now(), now())")
						.update();
				jdbc.sql("UPDATE painel_usuario SET login = 'ana.volta2' WHERE login = 'ana.volta'").update();
				assertThat(jdbc.sql("SELECT count(*) FROM painel_usuario WHERE login = 'ana.volta2'").query(Long.class).single()).isEqualTo(1L);
				// a resolução da V6 segue certa
				assertThat(jdbc.sql("SELECT cliente_do_login('ana.volta2')").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
		// nada da V10 muda tabela, política nem coluna de public: as tabelas continuam com RLS forçado e uma política
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(rs.getLong(2)).isEqualTo(61);
		}
	}

	@Test
	void a_aplicacao_anterior_sem_o_schema_equipe_no_search_path_nunca_o_enxerga_como_tabela_de_public() throws SQLException {
		// a conferência da imagem anterior só lê pg_class de public: tabela em equipe não conta como tabela sem tenant_id
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery(
						"SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relname = 'membro'")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
	}
}
