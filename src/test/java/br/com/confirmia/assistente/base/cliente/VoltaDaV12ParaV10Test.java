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
 * A volta de 12 para 10 (spec F4, F4b, CAF4.24): a V11 e a V12 só acrescentam (uma tabela de acesso, o modelo comercial, duas funções, um GRANT de coluna e a coluna {@code webhook_evento.suspenso} com DEFAULT), as tabelas no
 * schema {@code equipe}. A imagem da F4a (a {@code ConferenciaDoIsolamento} dela, que confere também o schema {@code equipe}) sobe sobre o banco na V12,
 * lê e grava, e o Flyway dela ignora as versões que não conhece. A tabela de compatibilidade do rollback (12 → 11 → 10) está em
 * {@code deploy/tests/test_flyway_no_rollback.py}.
 */
class VoltaDaV12ParaV10Test {

	@Test
	void o_flyway_da_imagem_da_f4a_ignora_a_v11_e_a_v12_ja_aplicadas() {
		var banco = PostgresDeTeste.migrado();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("10")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 11 e a 12 são de versão futura para quem só conhece até a 10").isZero();
		anterior.validate();
		assertThat(Integer.parseInt(anterior.info().current().getVersion().getVersion())).isGreaterThanOrEqualTo(12);
	}

	@Test
	void a_conferencia_e_a_aplicacao_da_f4a_aceitam_o_banco_na_v12() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			// a conferência da imagem da F4a (public e o schema equipe) é a que está em produção de código: a V11 e a V12 não mudam nada do que ela confere
			new ConferenciaDaImagemDaF4a(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			// a aplicação da F4a segue gravando e lendo como sempre: negócio no cliente, o dono na camada
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('f4b-sobre-v12', 'p', 'm', now(), now())")
						.update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'f4b-sobre-v12'").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em) VALUES ('ana.volta12', 'Ana', 'x', now(), now())")
						.update();
			});
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				jdbc.sql(
						"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('bia.volta12', 'Bia', 'x', 'equipe', now(), now())")
						.update();
				assertThat(jdbc.sql("SELECT count(*) FROM equipe.membro WHERE login = 'bia.volta12'").query(Long.class).single()).isEqualTo(1L);
				return null;
			});
		}
		finally {
			pool.close();
		}
		// public não mudou: as 36 tabelas de negócio e a cliente seguem com RLS forçado
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(rs.getLong(2)).isEqualTo(46); // 33 de antes (com a V13) mais o aceite da V14 (C1), o próximo passo da V16 (VP), o painel da V20 (P2), o relatório da V21 (R1), o formulário de ativação da V22 (C3) e o valor médio da V26 (R3)
		}
	}
}
