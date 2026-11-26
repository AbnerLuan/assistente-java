package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.List;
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
 * QA da F3c (CAF3.35, D18): a volta de 9 para 8 (e para 7, que é a imagem da F3a): a V9 só acrescenta colunas com DEFAULT, um índice parcial e um índice
 * único que o código anterior já respeita. A imagem anterior (label 7 ou 8) roda igual sobre um banco na V9: o Flyway dela ignora a V9 aplicada, a
 * conferência do isolamento que ela roda na subida aceita o schema e o INSERT de três colunas dela em {@code webhook_evento} continua certo.
 */
class VoltaDaV9ParaV8Test {

	@Test
	void caf3_35_a_imagem_anterior_de_label_7_ou_8_ignora_a_v9_ja_aplicada_e_o_schema_novo_nao_a_estranha() {
		var banco = PostgresDeTeste.migrado();
		// a V8 é da F3b e ainda não está nesta branch: o label 8 entra sozinho quando a migração existir
		boolean temV8 = java.util.Arrays.stream(Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration")
				.placeholders(Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load().info().all())
				.anyMatch(m -> m.getVersion() != null && "8".equals(m.getVersion().getVersion()));
		for (String label : temV8 ? List.of("7", "8") : List.of("7")) {
			var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(label)
					.placeholders(Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
			assertThat(anterior.migrate().migrationsExecuted).as("label " + label + ": nada a aplicar, a 9 é futura para ela").isZero();
			anterior.validate();
			assertThat(anterior.info().current().getVersion().getVersion()).as("a V9 segue aplicada, e a V12 também (a F4a e a F4b)").isEqualTo("12");
			assertThat(anterior.info().current().getVersion().getVersion()).as("a V9 segue aplicada, e a V13 também (a VR)").isEqualTo("13");
		}
	}

	@Test
	void caf3_35_a_imagem_anterior_grava_evento_como_tratado_ignora_o_recebido_e_a_conferencia_da_subida_dela_aceita_o_banco() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		banco.semearComoDono(1,
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (101, 'PENDENTE', now(), 'recebido', '{\"a\":1}', 1, now())");
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoIsolamento(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				// o INSERT de três colunas da F3b/F3a
				int novo = jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (101, 'DA-IMAGEM-ANTIGA', now()) "
						+ "ON CONFLICT(numero_id, wa_msg_id) DO NOTHING").update();
				assertThat(novo).isEqualTo(1);
				assertThat(jdbc.sql("SELECT estado FROM webhook_evento WHERE wa_msg_id = 'DA-IMAGEM-ANTIGA'").query(String.class).single())
						.isEqualTo("tratado");
				// o evento que a F3c deixou recebido: para a imagem anterior ele é "repetido" (ela o ignora, como o perde na volta)
				int repetido = jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (101, 'PENDENTE', now()) "
						+ "ON CONFLICT(numero_id, wa_msg_id) DO NOTHING").update();
				assertThat(repetido).isZero();
				// a mensagem recebida do ATENDIMENTO que a imagem anterior grava (sem ON CONFLICT) segue certa
				jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) VALUES (101, 'j', 'user', 'c', now(), 'M-ANTIGA')")
						.update();
			});
		}
		finally {
			pool.close();
		}
		try (var c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'PENDENTE' AND estado = 'recebido'")) {
			rs.next();
			assertThat(rs.getLong(1)).as("o pendente segue lá").isEqualTo(1);
		}
	}

}
