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
 * Spec O6: a volta de 40 para a anterior. A V40 só acrescenta uma coluna nula em log_servidor (o cliente de cada registro) e um índice; a imagem anterior sobe sobre o banco na V40 sem aplicar
 * nada, valida, e o INSERT dela no log (que nomeia as colunas) segue valendo e grava o registro como "do sistema" (cliente nulo). O elo {@code 40) echo 39} e o rótulo da imagem são conferidos
 * no teste de deploy ({@code test_flyway_no_rollback.py}), não aqui.
 */
class VoltaDaV40ParaV39Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v40_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 40)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 40 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V40 segue aplicada, e a V41 também").isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v40_e_a_escrita_de_negocio_funciona() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('a-sobre-v40', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'a-sobre-v40'").query(Long.class).single()).isEqualTo(1L);
			});
			String login = ContextoDoCliente.executar(new IdDoCliente(1),
					() -> jdbc.sql("SELECT login FROM painel_usuario ORDER BY id LIMIT 1").query(String.class).single());
			assertThat(ContextoDoCliente.global(() -> jdbc.sql("SELECT cliente_do_login(?)").param(login).query(Long.class).single()))
					.as("o login resolve o cliente 1").isEqualTo(1L);
			// o INSERT da imagem anterior no log (sem a coluna nova) segue valendo: o registro fica sem cliente, "do sistema"
			ContextoDoCliente.global(() -> jdbc.sql(
					"INSERT INTO log_servidor (criado_em, nivel, origem, mensagem, traceback) VALUES (now(), 'INFO', 'imagem.anterior', 'sobre a v40', NULL)")
					.update());
			assertThat(ContextoDoCliente
					.global(() -> jdbc.sql("SELECT cliente_id IS NULL FROM log_servidor WHERE origem = 'imagem.anterior'").query(Boolean.class).single()))
					.as("sem cliente").isTrue();
		}
		finally {
			pool.close();
		}
	}
}
