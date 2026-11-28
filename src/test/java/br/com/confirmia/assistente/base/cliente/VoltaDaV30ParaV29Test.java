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
 * CAT.7 (spec T): a volta de 30 para a 29. A V30 só acrescenta a coluna {@code tema} (com padrão) a {@code painel_do_cliente}; a imagem anterior sobe sobre o banco na V30 sem aplicar nada,
 * valida, e o login e a escrita de negócio funcionam como nela, inclusive o INSERT dela em {@code painel_do_cliente}, que não conhece a coluna. O elo {@code 30) echo 29} está no
 * {@code atualizar-java.sh} e o rótulo da imagem é 30.
 */
class VoltaDaV30ParaV29Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v30_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("29").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 30 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V30 segue aplicada").isEqualTo("30");
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v30_e_a_escrita_na_tabela_do_painel_funciona() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('a-sobre-v30', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'a-sobre-v30'").query(Long.class).single()).isEqualTo(1L);
				// o upsert da identidade da imagem anterior (V23), sem a coluna do tema: recebe o padrão e o update dela não mexe no tema
				jdbc.sql(
						"INSERT INTO painel_do_cliente (nome_exibicao, atualizado_em) VALUES ('Nome Sintetico', now()) ON CONFLICT ON CONSTRAINT painel_do_cliente_pkey DO UPDATE SET "
								+ "nome_exibicao = EXCLUDED.nome_exibicao, atualizado_em = EXCLUDED.atualizado_em")
						.update();
				assertThat(jdbc.sql("SELECT tema FROM painel_do_cliente").query(String.class).single()).isEqualTo("deu-retorno");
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
	void a_v30_so_acrescenta_e_o_deploy_conhece_o_elo_30_para_29_e_o_rotulo_30() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V30__tema_do_cliente.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \\t]*(DROP[ \\t]+(TABLE|FUNCTION|COLUMN)|TRUNCATE|DELETE)\\b")
				.doesNotContainPattern("(?im)^[ \\t]*ALTER[ \\t]+TABLE[ \\t]+(?!painel_do_cliente\\s)");
		assertThat(Files.readString(Path.of("deploy/vps/atualizar-java.sh"))).contains("30) echo 29 ;;");
		assertThat(Files.readString(Path.of("Dockerfile"))).contains("LABEL br.com.confirmia.flyway=\"30\"");
	}
}
