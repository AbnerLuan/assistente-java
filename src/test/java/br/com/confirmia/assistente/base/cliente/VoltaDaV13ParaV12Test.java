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
 * A volta de 13 para 12 (spec "Atendimento que vende", fatia VR; a F4b ocupa a V11 e a V12): a V13 só acrescenta (três tabelas com RLS e uma coluna
 * nullable em {@code limite_do_cliente}). A imagem anterior (rótulo 12, a da F4b) sobe sobre o banco na V13, lê e grava como sempre e apaga a conversa que tem
 * reserva de retomada (ON DELETE CASCADE). Não há script de volta; a tabela de compatibilidade do {@code atualizar-java.sh} diz {@code 13) echo 12}
 * enquanto a F4b não entra.
 */
class VoltaDaV13ParaV12Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v13_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("12")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 13 é de versão futura para quem só conhece até a 12").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion())
				.as("a V13 segue aplicada, e a V15, a V16, a V18 e a V19 também (a VE, a VP, o suporte, a P2, a R1, a C3, a P3, a P4, a S4, a R3 e a J)")
				.isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void a_conferencia_da_imagem_anterior_e_a_aplicacao_dela_aceitam_o_banco_na_v13() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('vr-sobre-v13', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'vr-sobre-v13'").query(Long.class).single()).isEqualTo(1L);
				// a imagem anterior lê os limites (a coluna nova é nullable e ela nem a conhece)
				jdbc.sql("SELECT mensagens_por_hora, custo_ia_mes_usd, envio_em_massa_por_dia FROM limite_do_cliente").query().listOfRows();
				// a conversa semeada já tem reserva de retomada: apagá-la leva a reserva junto (cascade), como a retenção da imagem anterior faz
				assertThat(jdbc.sql("SELECT count(*) FROM retomada_envio").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql("DELETE FROM atendimento_pedido").update();
				jdbc.sql("DELETE FROM atendimento_evento").update();
				jdbc.sql("DELETE FROM atendimento_conversa").update();
				jdbc.sql("DELETE FROM atendimento_envio_painel").update();
				jdbc.sql("DELETE FROM mensagem").update();
				jdbc.sql("DELETE FROM fato").update();
				jdbc.sql("DELETE FROM perfil").update();
				jdbc.sql("DELETE FROM lembrete").update();
				jdbc.sql("DELETE FROM conversa").update();
				assertThat(jdbc.sql("SELECT count(*) FROM retomada_envio").query(Long.class).single()).isZero();
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("toda tabela de negócio, as 3 novas da V13, o aceite da V14 e a da V16 inclusive, com RLS forçado")
					.isEqualTo(rs.getLong(2))
					.isEqualTo(64);
		}
	}
}
