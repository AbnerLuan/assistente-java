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
 * A volta de 22 para a anterior (spec C, C3): a V22 só acrescenta uma tabela de negócio com tenant_id, RLS e a política padrão ({@code formulario_de_ativacao}), uma coluna anulável em
 * {@code equipe.ativacao} e funções do papel do resolvedor. A imagem anterior sobe sobre o banco na V22, lê e grava como sempre; não há script de volta (a tabela de compatibilidade do
 * {@code atualizar-java.sh} diz {@code 22) echo 21}). <b>Para a integração:</b> nesta branch a anterior é a V17 (a maior migração abaixo da 22 que existe); com a V18 a V21 na {@code main} ela
 * passa a ser a V21 sem mudar uma linha do teste (a anterior é calculada), e a contagem de tabelas com RLS soma as das outras fatias.
 */
class VoltaDaV22ParaV17Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v17_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		// A anterior é a maior migração abaixo da 22 que existe: a V21 depois da integração, a V17 nesta branch
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 22)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo)
				.placeholders(placeholders).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 22 é de versão futura para quem só conhece até a 16").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V22 segue aplicada").isEqualTo("22");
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
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('c3-sobre-v22', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'c3-sobre-v22'").query(Long.class).single()).isEqualTo(1L);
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
			assertThat(rs.getLong(1)).as("toda tabela de negócio, o formulário de ativação da V22 inclusive, com RLS forçado").isEqualTo(rs.getLong(2))
					.isEqualTo(37);
		}
	}
}
