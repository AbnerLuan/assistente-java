package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * Spec I1: a volta de 34 para a anterior. A V34 só acrescenta tabelas do schema equipe, duas funções e três colunas nullable em {@code uso}; a imagem anterior (V32; a V33 é
 * da spec D e ainda não entrou) sobe sobre o banco na V34 sem aplicar nada, valida, e o login e a escrita de negócio, inclusive o INSERT em {@code uso} sem as colunas
 * novas, funcionam como nela. O elo {@code 34) echo 33} está no {@code atualizar-java.sh} (a cadeia só fecha quando a D1 entrar) e o rótulo da imagem é 34.
 */
class VoltaDaV34ParaV33Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v30_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("32").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 34 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V34 segue aplicada").isEqualTo("34");
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v34_e_a_escrita_de_negocio_funciona() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('a-sobre-v34', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'a-sobre-v34'").query(Long.class).single()).isEqualTo(1L);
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

	@Test
	void o_elo_34_para_33_e_o_rotulo_da_imagem_existem() throws IOException {
		assertThat(Files.readString(Path.of("deploy/vps/atualizar-java.sh"))).contains("34) echo 33 ;;");
		assertThat(Files.readString(Path.of("Dockerfile"))).contains("LABEL br.com.confirmia.flyway=\"34\"");
	}
}
