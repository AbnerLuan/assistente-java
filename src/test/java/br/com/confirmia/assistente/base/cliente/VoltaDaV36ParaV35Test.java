package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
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
 * Spec I3: a volta de 36 para a anterior. A V36 só acrescenta três funções de leitura do schema equipe, uma permissão de coluna e valores em colunas que a imagem anterior
 * (V34; a V35 é de outra frente) já lê; ela sobe sobre o banco na V36 sem aplicar nada, valida, e o login e a escrita de negócio funcionam como nela. O elo
 * {@code 36) echo 35} e o rótulo da imagem são conferidos no teste de deploy ({@code test_flyway_no_rollback.py}), não aqui.
 */
class VoltaDaV36ParaV35Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v36_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("34").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 36 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V36 segue aplicada, e da V37 à V41 também").isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v36_e_a_escrita_de_negocio_funciona() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('a-sobre-v36', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'a-sobre-v36'").query(Long.class).single()).isEqualTo(1L);
			});
			// o INSERT em uso da imagem anterior, sem as colunas novas
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'resposta', 0, now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM uso WHERE jid = 'j' AND ia_regras_versao IS NULL").query(Long.class).single()).isEqualTo(1L);
			});
			String login = ContextoDoCliente.executar(new IdDoCliente(1),
					() -> jdbc.sql("SELECT login FROM painel_usuario ORDER BY id LIMIT 1").query(String.class).single());
			assertThat(ContextoDoCliente.global(() -> jdbc.sql("SELECT cliente_do_login(?)").param(login).query(Long.class).single()))
					.as("o login resolve o cliente 1").isEqualTo(1L);
		}
		finally {
			pool.close();
		}
	}
}
