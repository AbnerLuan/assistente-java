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
 * A volta de 8 para 7 (spec F3, F3b, D18): a V8 só acrescenta duas tabelas (com {@code tenant_id}, RLS forçado e a política padrão) e dois índices. A
 * imagem da F3a (label 7) roda igual sobre um banco na V8: o Flyway dela ignora a V8 aplicada, a conferência do isolamento que ela roda na subida aceita
 * as tabelas novas e a aplicação lê e grava como antes.
 */
class VoltaDaV8ParaV7Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v8_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var aplicadas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("7")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(aplicadas.migrate().migrationsExecuted).as("nada a aplicar: a 8 é de versão futura para quem só conhece até a 7").isZero();
		aplicadas.validate();
		assertThat(aplicadas.info().current().getVersion().getVersion()).as("a V8 segue aplicada, e a V12 também (a F4a e a F4b)").isEqualTo("12");
		assertThat(aplicadas.info().current().getVersion().getVersion()).as("a V8 segue aplicada, e a V13 também (a VR)").isEqualTo("13");
	}

	@Test
	void a_conferencia_do_isolamento_e_a_aplicacao_da_f3a_aceitam_o_banco_na_v8() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			// a conferência que a imagem da F3a roda na subida (esta é a mesma classe: a F3b não a alterou)
			new ConferenciaDoIsolamento(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('f3a-sobre-v8', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'f3a-sobre-v8'").query(Long.class).single()).isEqualTo(1L);
				assertThat(jdbc.sql("SELECT count(*) FROM clientes_do_percurso()").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
	}
}
