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
 * A volta de 16 para 15 (spec "Atendimento que vende", fatia VP; a ordem de merge prevista é C1 (V14), VE (V15) e VP (V16)): a V16 só acrescenta uma tabela
 * com tenant_id, RLS e a política padrão ({@code proximo_passo}). A imagem anterior (rótulo 15) sobe sobre o banco na V16, lê e grava como sempre e apaga a
 * conversa que tem resumo de próximo passo (ON DELETE CASCADE). Não há script de volta; a tabela de compatibilidade do {@code atualizar-java.sh} diz
 * {@code 16) echo 15}. Enquanto a C1 e a VE não entram na {@code main} a V14 e a V15 não existem em {@code db/migration}: o alvo da imagem anterior é a maior abaixo da 16 e vale
 * igual (nada a aplicar, a 16 é de versão futura para quem só conhece até a 15).
 */
class VoltaDaV16ParaV15Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v16_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		// A anterior é a maior migração abaixo da 16 que existe: a 15 quando a VE entrar, a 13 (a VR) até lá
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 16)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo)
				.placeholders(placeholders).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 16 é de versão futura para quem só conhece até a 15").isZero();
		anterior.validate();
<<<<<<< HEAD
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V16 segue aplicada, e a V18, a V19, a V20, a V21, a V22, a V23, a V24 e a V25 também").isEqualTo("25");
=======
<<<<<<< HEAD
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V16 segue aplicada, e a V18, a V19, a V20, a V21, a V22, a V23 e a V24 também").isEqualTo("24");
=======
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V16 segue aplicada, e a V18, a V19, a V20, a V21, a V22 e a V23 também")
				.isEqualTo("23");
>>>>>>> origin/spec-p3-plano-e-ajuda
>>>>>>> origin/spec-p4-equipe-da-clinica
	}

	@Test
	void a_conferencia_da_imagem_anterior_e_a_aplicacao_dela_aceitam_o_banco_na_v16() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('vp-sobre-v16', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'vp-sobre-v16'").query(Long.class).single()).isEqualTo(1L);
				// a conversa semeada já tem resumo de próximo passo: apagá-la leva o resumo junto (cascade), como a retenção da imagem anterior faz
				assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql("DELETE FROM atendimento_pedido").update();
				jdbc.sql("DELETE FROM atendimento_evento").update();
				jdbc.sql("DELETE FROM atendimento_conversa").update();
				jdbc.sql("DELETE FROM atendimento_envio_painel").update();
				jdbc.sql("DELETE FROM mensagem").update();
				jdbc.sql("DELETE FROM fato").update();
				jdbc.sql("DELETE FROM perfil").update();
				jdbc.sql("DELETE FROM lembrete").update();
				jdbc.sql("DELETE FROM conversa").update();
				assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single()).isZero();
			});
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("toda tabela de negócio, a nova da V16 inclusive, com RLS forçado").isEqualTo(rs.getLong(2)).isEqualTo(39);
		}
	}
}
