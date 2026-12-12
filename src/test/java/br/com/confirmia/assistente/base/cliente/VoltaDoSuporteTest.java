package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * A volta do suporte (spec Suporte, S1, S2 e S4; CAS.21): a V18 (resumo do cliente), a V19 (registro de atendimento e a coluna {@code avisos_mes}) e a V25 (alerta da equipe) só acrescentam no schema
 * {@code equipe}. A imagem anterior (o Flyway só conhece até a migração anterior à V18) sobe sobre o banco na V25: nada a aplicar, a conferência de subida (que olha só
 * {@code public}) aceita as tabelas novas e ela lê e grava como sempre, sem tocar nas linhas da camada da equipe. Não há script de volta; a tabela de compatibilidade do
 * {@code atualizar-java.sh} diz {@code 25) echo 24}, {@code 19) echo 18} e {@code 18) echo 17}.
 */
class VoltaDoSuporteTest {

	private static final Map<String, String> PLACEHOLDERS = Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v18_a_v19_e_a_v25_ja_aplicadas() {
		var banco = PostgresDeTeste.migrado();
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(PLACEHOLDERS).load();
		// A anterior é a maior migração abaixo da 18 que existe (a 17 da C2, quando ela entrar na main; a 16 até lá)
		String alvo = Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 18)
				.max(Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(PLACEHOLDERS)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 18, a 19 e a 25 são de versão futura para quem só conhece até a " + alvo)
				.isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V18 e a V19 seguem aplicadas, até a V26 (P2, R1, C3, P3, P4, S4 R3 e J)")
				.isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void a_conferencia_e_a_aplicacao_da_imagem_anterior_aceitam_o_banco_na_v25_sem_tocar_na_camada_da_equipe() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (id, login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES (9, 'volta.suporte', 'V', 'x', 'equipe', now(), now())");
			s.execute("INSERT INTO equipe.resumo_do_cliente (cliente_id, calculado_em, avisos_mes) VALUES (1, now(), '{}')");
			s.execute(
					"INSERT INTO equipe.atendimento_de_suporte (cliente_id, membro_id, em, canal, minutos, resumo, criado_em) VALUES (1, 9, now(), 'outro', 5, 'sintetico', now())");
			s.execute("INSERT INTO equipe.alerta_da_equipe (cliente_id, tipo, dia, enviado_em) VALUES (1, 'numero_desconectado', current_date, now())");
		}
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('suporte-sobre-v25', 'p', 'm', now(), now())")
						.update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'suporte-sobre-v25'").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery(
						"SELECT (SELECT count(*) FROM equipe.resumo_do_cliente), (SELECT count(*) FROM equipe.atendimento_de_suporte), (SELECT count(*) FROM equipe.alerta_da_equipe)")) {
			rs.next();
			assertThat(rs.getLong(1)).as("o resumo ficou como estava").isEqualTo(1);
			assertThat(rs.getLong(2)).as("o registro ficou como estava").isEqualTo(1);
			assertThat(rs.getLong(3)).as("o alerta ficou como estava").isEqualTo(1);
		}
	}
}
