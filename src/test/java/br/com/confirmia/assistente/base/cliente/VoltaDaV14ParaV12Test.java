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
 * A volta de 14 para 12 (spec C, C1, CAC.26): a V14 só acrescenta (uma tabela de negócio com tenant_id e política, uma tabela da camada, uma coluna anulável,
 * funções) e alarga o CHECK de {@code cliente.situacao}. A imagem anterior (a F4b, V12) sobe sobre o banco na V14, com a conferência dela (copiada), lê e grava, e o
 * login e o webhook do cliente da instalação seguem. Um cliente {@code pendente} (que ela não conhece) não tem permissão nenhuma na imagem anterior. A V13 é da VR (ainda não entrou): quando entrar, a volta passa a ser de 14 para 13 e este teste acompanha. O número da
 * migração se renumera na integração com a F4b e a VR (o Flyway roda sem outOfOrder); este teste acompanha.
 */
class VoltaDaV14ParaV12Test {

	@Test
	void o_flyway_da_imagem_anterior_ignora_a_v14_ja_aplicada() {
		var banco = PostgresDeTeste.migrado();
		var anterior = Flyway.configure().dataSource(banco.comoDonoSemCliente()).locations("classpath:db/migration").target("12")
				.placeholders(java.util.Map.of("usuario_app", PostgresDeTeste.APP, "usuario_resolvedor", SchemaDoPostgres.PAPEL_RESOLVEDOR)).load();
		assertThat(anterior.migrate().migrationsExecuted).as("nada a aplicar: a 14 é de versão futura para quem só conhece até a 12").isZero();
		anterior.validate();
		assertThat(Integer.parseInt(anterior.info().current().getVersion().getVersion())).isGreaterThanOrEqualTo(14);
	}

	@Test
	void a_imagem_anterior_sobe_le_e_grava_sobre_o_banco_na_v14() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			// a conferência que a imagem anterior roda na subida (só public, com as tabelas que ela conhece e a política da V5 em todas as de negócio, a nova inclusive)
			new ConferenciaDaImagemDaF4a(jdbc).conferir();
			new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(new MockEnvironment())).conferir();
			new ConferenciaDoIsolamento(jdbc).conferir();
			ContextoDoCliente.executar(new IdDoCliente(1), () -> {
				jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('c1-sobre-v14', 'p', 'm', now(), now())").update();
				assertThat(jdbc.sql("SELECT count(*) FROM agente WHERE nome = 'c1-sobre-v14'").query(Long.class).single()).isEqualTo(1L);
				jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em) VALUES ('ana.volta14', 'Ana', 'x', now(), now())")
						.update();
				assertThat(jdbc.sql("SELECT cliente_do_login('ana.volta14')").query(Long.class).single()).isEqualTo(1L);
				// o webhook do cliente da instalação: a instância do número resolve para ele sobre o banco na V14 (R5)
				jdbc.sql("INSERT INTO numero (instancia, apelido, criado_em) VALUES ('atend-volta14', 'n', now())").update();
				assertThat(jdbc.sql("SELECT cliente_da_instancia('atend-volta14')").query(Long.class).single()).isEqualTo(1L);
				// a linha de limites do cliente da instalação tem a coluna nova nula (sem limite) e a leitura de colunas nomeadas da anterior segue
				assertThat(jdbc.sql("SELECT mensagens_por_hora, custo_ia_mes_usd, envio_em_massa_por_dia FROM limite_do_cliente").query().listOfRows())
						.hasSize(1);
			});
		}
		finally {
			pool.close();
		}
	}

	@Test
	void a_v14_so_acrescenta_nada_que_existia_perde_politica_ou_tabela() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FILTER (WHERE relrowsecurity AND relforcerowsecurity), count(*) FROM pg_class "
						+ "WHERE relnamespace = 'public'::regnamespace AND relkind = 'r' AND relname NOT IN ('flyway_schema_history', 'parceiro', 'meta', 'log_servidor', 'painel_passe_usado')")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(rs.getLong(2)).isEqualTo(31);
		}
	}

	@Test
	void cliente_pendente_na_imagem_anterior_e_so_um_cliente_sem_permissao_e_a_situacao_nova_cabe_no_check() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			s.execute("INSERT INTO cliente (id, nome, situacao) VALUES (7, 'Pendente', 'pendente')");
			try (var rs = s.executeQuery("SELECT count(*) FROM painel_permissao WHERE tenant_id = 7")) {
				rs.next();
				assertThat(rs.getLong(1)).isZero();
			}
		}
	}
}
