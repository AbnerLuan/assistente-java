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
 * CAG3 (spec G, G3): a volta de 35 para a anterior. A V35 só acrescenta uma tabela com tenant_id, RLS e a política padrão ({@code contato_ignorado}); a imagem anterior sobe sobre o banco na V35 sem
 * aplicar nada e valida. O elo {@code 35) echo 34} e o rótulo da imagem são conferidos em {@code deploy/tests} (arquivos de deploy não disparam o Maven). A V33 (D) e a V34 (I1) são de outras frentes e ainda
 * não estão nesta branch: o alvo da imagem anterior é a maior migração abaixo da 35 que existe (na integração, a 34).
 */
class VoltaDaV35ParaV34Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v35_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 35)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 35 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V35 segue aplicada, e da V36 à V41 também").isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v35_e_a_escrita_de_negocio_funciona() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('g3-sobre-v35', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'g3-sobre-v35'").query(Long.class).single()).isEqualTo(1L);
				// a tabela nova convive com o que a imagem anterior escreve: o número da semente e uma marca da G3
				long numero = jdbc.sql("SELECT min(id) FROM numero").query(Long.class).single();
				jdbc.sql("INSERT INTO contato_ignorado (numero_id, contato, criado_em, criado_por) VALUES (?, '5542999998888', now(), 'teste')").param(numero)
						.update();
				assertThat(jdbc.sql("SELECT count(*) FROM contato_ignorado").query(Long.class).single()).isEqualTo(1L);
			});
		}
		finally {
			pool.close();
		}
	}

	@Test
	void a_v35_so_acrescenta() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V35__contato_ignorado.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \t]*ALTER[ \t]+TABLE[ \t]+(?!contato_ignorado)")
				.doesNotContainPattern("(?im)^[ \t]*(DROP|TRUNCATE|DELETE)\b");
	}
}
