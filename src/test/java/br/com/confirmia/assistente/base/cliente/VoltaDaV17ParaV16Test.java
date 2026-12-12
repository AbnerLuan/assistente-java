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
 * A volta de 17 para 16 (spec C, C2): a V17 só acrescenta uma tabela de negócio com tenant_id, RLS e a política padrão ({@code identidade_do_usuario}), três tabelas da camada da equipe
 * ({@code cadastro}, {@code codigo}, {@code tentativa}) e funções do papel do resolvedor. A imagem anterior (rótulo 16) sobe sobre o banco na V17, lê e grava como sempre; não há script de volta
 * (a tabela de compatibilidade do {@code atualizar-java.sh} diz {@code 17) echo 16}).
 */
class VoltaDaV17ParaV16Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v17_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		// A anterior é a maior migração abaixo da 16 que existe: a 15 quando a VE entrar, a 13 (a VR) até lá
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 17)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo)
				.placeholders(placeholders).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 17 é de versão futura para quem só conhece até a 16").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V17 segue aplicada, e a V18 e a V19 também (o suporte), até a V27 (a J)")
				.isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void a_conferencia_da_imagem_anterior_e_a_aplicacao_dela_aceitam_o_banco_na_v17() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('c2-sobre-v17', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'c2-sobre-v17'").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql("DELETE FROM atendimento_pedido").update();
				jdbc.sql("DELETE FROM atendimento_evento").update();
				jdbc.sql("DELETE FROM atendimento_conversa").update();
				jdbc.sql("DELETE FROM atendimento_envio_painel").update();
				jdbc.sql("DELETE FROM mensagem").update();
				jdbc.sql("DELETE FROM fato").update();
				jdbc.sql("DELETE FROM perfil").update();
				jdbc.sql("DELETE FROM lembrete").update();
				jdbc.sql("DELETE FROM conversa").update();
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("toda tabela de negócio, a identidade do usuário da V17 inclusive, com RLS forçado").isEqualTo(rs.getLong(2))
					.isEqualTo(64);
		}
	}
}
