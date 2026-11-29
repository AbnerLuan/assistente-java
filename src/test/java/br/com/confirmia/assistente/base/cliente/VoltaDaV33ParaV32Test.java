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
 * CAD1 (spec D, D1): a volta de 33 para a 32. A V33 só acrescenta a tabela {@code equipe.dados_cadastrais}, uma coluna com padrão em {@code equipe.conta} e funções (a aprovação mantém a
 * assinatura); a imagem anterior sobe sobre o banco na V33 sem aplicar nada, valida, confere o isolamento (a tabela nova tem RLS forçada e a política única) e o login e a escrita de negócio
 * funcionam como nela. O elo {@code 33) echo 32} está no {@code atualizar-java.sh} e o rótulo da imagem é 33.
 */
class VoltaDaV33ParaV32Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v33_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("32").placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 33 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V33 segue aplicada").isEqualTo("33");
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v33_e_a_escrita_de_negocio_funciona() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('a-sobre-v33', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'a-sobre-v33'").query(Long.class).single()).isEqualTo(1L);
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
	void o_elo_33_para_32_e_o_rotulo_da_imagem_existem() throws IOException {
		assertThat(Files.readString(Path.of("deploy/vps/atualizar-java.sh"))).contains("33) echo 32 ;;");
		assertThat(Files.readString(Path.of("Dockerfile"))).contains("LABEL br.com.confirmia.flyway=\"33\"");
	}
}
