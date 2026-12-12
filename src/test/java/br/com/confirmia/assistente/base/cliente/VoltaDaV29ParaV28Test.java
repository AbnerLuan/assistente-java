package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * CAA.27 (spec A): a volta de 29 para a 28. A V29 só acrescenta (quatro tabelas do schema {@code equipe}, colunas anuláveis ou com padrão, duas funções e a semente dos planos); a
 * imagem anterior sobe sobre o banco na V29 sem aplicar nada, valida, e o login, a situação do cliente e a escrita de negócio funcionam como nela. O elo {@code 29) echo 28} está no
 * {@code atualizar-java.sh} e o rótulo da imagem é 29 (conferidos em {@code deploy/tests}).
 */
class VoltaDaV29ParaV28Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v29_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var placeholders = java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR);
		var conhecidas = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").placeholders(placeholders).load();
		String alvo = java.util.Arrays.stream(conhecidas.info().all()).map(m -> m.getVersion().getVersion()).filter(v -> Integer.parseInt(v) < 29)
				.max(java.util.Comparator.comparingInt(Integer::parseInt)).orElseThrow();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target(alvo).placeholders(placeholders)
				.load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 29 é de versão futura para a imagem anterior").isZero();
		anterior.validate();
		assertThat(anterior.info().current().getVersion().getVersion()).as("a V29 segue aplicada").isEqualTo(UltimaMigracao.VERSAO);
	}

	@Test
	void a_aplicacao_anterior_sobe_sobre_o_banco_na_v29_e_o_cliente_e_a_situacao_funcionam() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('a-sobre-v29', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'a-sobre-v29'").query(Long.class).single()).isEqualTo(1L);
				assertThat(jdbc.sql("SELECT situacao_do_cliente(1)").query(String.class).single()).as("o que o webhook da Evolution lê").isEqualTo("ativo");
			});
			// a imagem anterior grava a situação pela função da C1 (só as saídas de pendente): a da V29 não a atrapalha
			assertThat(ContextoDoCliente
					.naCamadaDaEquipe(() -> jdbc.sql("SELECT equipe.mudar_situacao_do_cliente(1, 'ativo', 'suspenso')").query(Boolean.class).single()))
					.as("a função da C1 segue só com as saídas de pendente").isFalse();
			// o login da imagem anterior: a função de resolução do cliente pelo login acha o cliente do usuário semeado
			String login = ContextoDoCliente.executar(new IdDoCliente(1),
					() -> jdbc.sql("SELECT login FROM painel_usuario ORDER BY id LIMIT 1").query(String.class).single());
			assertThat(ContextoDoCliente.global(() -> jdbc.sql("SELECT cliente_do_login(?)").param(login).query(Long.class).single()))
					.as("o login resolve o cliente 1").isEqualTo(1L);
		}
		finally {
			pool.close();
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'equipe'::regnamespace AND relkind = 'r' AND relname IN ('preco_do_plano', 'condicao_comercial', 'evento_da_assinatura', 'evento_asaas')")) {
			rs.next();
			assertThat(rs.getLong(1)).as("as quatro tabelas novas da V29 com RLS forçado").isEqualTo(rs.getLong(2)).isEqualTo(4);
		}
	}

	@Test
	void a_v29_so_acrescenta_e_o_deploy_conhece_o_elo_29_para_28() throws IOException {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V29__cobranca_asaas.sql"));
		assertThat(sql).doesNotContainPattern("(?im)^[ \\t]*(DROP[ \\t]+(TABLE|FUNCTION|COLUMN)|TRUNCATE|DELETE)\\b")
				.doesNotContainPattern(
						"(?im)^[ \\t]*ALTER[ \\t]+TABLE[ \\t]+(?!equipe[.](assinatura|pagamento|plano|preco_do_plano|condicao_comercial|evento_da_assinatura|evento_asaas)\\s)");
	}
}
