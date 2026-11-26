package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * CAF3.1 e a regra do percurso (spec F3, F3a, D2 e D3): a função {@code clientes_do_percurso()} da V7 devolve só {@code (id, situacao)} de todos os
 * clientes, em ordem de id, a uma conexão sem cliente; a aplicação não vira o papel resolvedor nem lê outra coluna de {@code cliente}; o
 * {@link PercursoDosClientes} filtra pelo alcance, lê a lista a cada volta e roda cada unidade no contexto do seu cliente, sem deixar a falha de um
 * parar os outros. Pool de uma conexão como o de produção, sem passar pelo Spring.
 */
class PercursoDosClientesTest {

	private static final ZoneId UTC = ZoneId.of("UTC");
	private static Banco banco;
	private static HikariDataSource pool;
	private static PercursoDosClientes percurso;

	private ListAppender<ILoggingEvent> eventos;
	private Logger logger;

	@BeforeAll
	static void semear() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'B', 'ativo')");
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome, situacao) VALUES (3, 'Suspenso', 'suspenso')");
		banco.semearComoDono(4, "INSERT INTO cliente (id, nome, situacao) VALUES (4, 'Encerrado', 'encerrado')");
		pool = banco.poolSemClienteDaApp(UTC);
		percurso = new PercursoDosClientes(JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC))));
	}

	@AfterAll
	static void fechar() {
		pool.close();
	}

	@BeforeEach
	void capturar() {
		eventos = new ListAppender<>();
		eventos.start();
		logger = (Logger) LoggerFactory.getLogger(PercursoDosClientes.class);
		logger.addAppender(eventos);
	}

	@AfterEach
	void soltar() {
		logger.detachAppender(eventos);
	}

	private static List<Long> ids(List<IdDoCliente> clientes) {
		return clientes.stream().map(IdDoCliente::valor).toList();
	}

	@Test
	void caf3_1_a_funcao_devolve_so_id_e_situacao_dos_quatro_em_ordem_de_id_sem_cliente_na_conexao() throws SQLException {
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			var rs = s.executeQuery("SELECT * FROM clientes_do_percurso()");
			assertThat(rs.getMetaData().getColumnCount()).isEqualTo(2);
			assertThat(rs.getMetaData().getColumnName(1)).isEqualTo("id");
			assertThat(rs.getMetaData().getColumnName(2)).isEqualTo("situacao");
			var linhas = new ArrayList<String>();
			while (rs.next()) {
				linhas.add(rs.getLong(1) + ":" + rs.getString(2));
			}
			assertThat(linhas).containsExactly("1:ativo", "2:ativo", "3:suspenso", "4:encerrado");
			// o RLS segue fechando a tabela para a mesma conexão: sem cliente, nenhuma linha
			var tabela = s.executeQuery("SELECT count(*) FROM cliente");
			tabela.next();
			assertThat(tabela.getLong(1)).isZero();
		}
	}

	@Test
	void caf3_1_o_percurso_devolve_os_ativos_ou_todos_e_nada_fica_ligado() {
		assertThat(ContextoDoCliente.atual()).isEmpty();
		assertThat(ids(percurso.clientes(Alcance.ATIVOS))).containsExactly(1L, 2L);
		assertThat(ids(percurso.clientes(Alcance.TODOS))).containsExactly(1L, 2L, 3L, 4L);
		assertThat(ContextoDoCliente.atual()).isEmpty();
	}

	@Test
	void caf3_1_a_aplicacao_nao_vira_o_resolvedor_nem_le_outra_coluna_de_cliente_pela_funcao() throws SQLException {
		for (String comando : List.of("SET ROLE " + SchemaDoPostgres.PAPEL_RESOLVEDOR, "SET SESSION AUTHORIZATION " + SchemaDoPostgres.PAPEL_RESOLVEDOR,
				"ALTER FUNCTION clientes_do_percurso() OWNER TO " + PostgresDeTeste.APP,
				"CREATE OR REPLACE FUNCTION clientes_do_percurso() RETURNS TABLE (id bigint, situacao text) LANGUAGE sql AS $$ SELECT 1::bigint, 'x' $$",
				"ALTER FUNCTION instancias_do_webhook() SET search_path = public")) {
			try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
				s.execute(comando);
				throw new AssertionError("a aplicação não podia: " + comando);
			}
			catch (SQLException recusa) {
				assertThat(recusa.getSQLState()).as(comando).isIn("42501", "0LP01");
			}
		}
		try (Connection c = banco.comoSuperusuario().getConnection(); Statement s = c.createStatement()) {
			var rs = s.executeQuery("SELECT has_column_privilege('" + SchemaDoPostgres.PAPEL_RESOLVEDOR + "', 'cliente', 'id', 'SELECT'), "
					+ "has_column_privilege('" + SchemaDoPostgres.PAPEL_RESOLVEDOR + "', 'cliente', 'situacao', 'SELECT'), "
					+ "has_column_privilege('" + SchemaDoPostgres.PAPEL_RESOLVEDOR + "', 'cliente', 'nome', 'SELECT')");
			rs.next();
			assertThat(rs.getBoolean(1)).isTrue();
			assertThat(rs.getBoolean(2)).isTrue();
			assertThat(rs.getBoolean(3))
					.as("o nome do cliente: o resolvedor o lê desde a V11 (F4b), só para equipe.clientes(); clientes_do_percurso() não o devolve").isTrue();
		}
		try (Connection c = banco.comoAppSemCliente().getConnection(); Statement s = c.createStatement()) {
			assertThatThrownBy(() -> s.executeQuery("SELECT nome FROM clientes_do_percurso()")).isInstanceOf(SQLException.class);
		}
	}

	@Test
	void caf3_1_um_cliente_criado_depois_entra_na_volta_seguinte_sem_reiniciar() {
		var tratados = new ArrayList<Long>();
		percurso.paraCada(Alcance.ATIVOS, "teste", c -> tratados.add(c.valor()));
		assertThat(tratados).containsExactly(1L, 2L);
		banco.semearComoDono(5, "INSERT INTO cliente (id, nome, situacao) VALUES (5, 'Novo', 'ativo')");
		try {
			tratados.clear();
			percurso.paraCada(Alcance.ATIVOS, "teste", c -> tratados.add(c.valor()));
			assertThat(tratados).containsExactly(1L, 2L, 5L);
		}
		finally {
			banco.semearComoDono(5, "DELETE FROM cliente WHERE id = 5");
		}
	}

	@Test
	void cada_unidade_roda_no_contexto_do_seu_cliente_e_o_contexto_some_depois() {
		var vistos = new ArrayList<String>();
		var resultado = percurso.paraCada(Alcance.TODOS, "teste", c -> vistos.add(c + "=" + ContextoDoCliente.exigir()));
		assertThat(vistos).containsExactly("1=1", "2=2", "3=3", "4=4");
		assertThat(resultado.tratados()).isEqualTo(4);
		assertThat(resultado.falhas()).isZero();
		assertThat(ContextoDoCliente.atual()).isEmpty();
	}

	@Test
	void a_excecao_de_um_cliente_vira_error_com_a_tarefa_e_o_id_e_os_outros_seguem() {
		var tratados = new ArrayList<Long>();
		var resultado = percurso.paraCada(Alcance.TODOS, "tarefa-de-teste", c -> {
			if (c.valor() == 2) {
				throw new IllegalStateException("dado-secreto-do-cliente-2");
			}
			tratados.add(c.valor());
		});
		assertThat(tratados).containsExactly(1L, 3L, 4L);
		assertThat(resultado.tratados()).isEqualTo(3);
		assertThat(resultado.falhas()).isEqualTo(1);
		var erros = eventos.list.stream().filter(e -> e.getLevel() == Level.ERROR).toList();
		assertThat(erros).hasSize(1);
		assertThat(erros.getFirst().getFormattedMessage()).contains("tarefa-de-teste").contains("cliente 2");
		assertThat(eventos.list.toString()).as("a mensagem da exceção pode ter dado do cliente: nunca vai para o log").doesNotContain("dado-secreto");
		assertThat(erros.getFirst().getThrowableProxy().getMessage()).doesNotContain("dado-secreto");
	}

	@Test
	void cancelamento_e_interrupcao_nao_sao_engolidos() {
		var tratados = new ArrayList<Long>();
		assertThatThrownBy(() -> percurso.paraCada(Alcance.ATIVOS, "teste", c -> {
			tratados.add(c.valor());
			throw new CancellationException("desligando");
		})).isInstanceOf(CancellationException.class);
		assertThat(tratados).as("o laço parou no primeiro").containsExactly(1L);

		var depois = new ArrayList<Long>();
		try {
			assertThatThrownBy(() -> percurso.paraCada(Alcance.ATIVOS, "teste", c -> {
				depois.add(c.valor());
				Thread.currentThread().interrupt();
				throw new IllegalStateException("falha com a thread interrompida");
			})).isInstanceOf(CancellationException.class);
			assertThat(depois).containsExactly(1L);
		}
		finally {
			Thread.interrupted();
		}
	}

	@Test
	void contexto_ja_ligado_de_outro_cliente_so_deixa_passar_o_proprio() {
		var resultado = ContextoDoCliente.executar(new IdDoCliente(2), () -> {
			var tratados = new ArrayList<Long>();
			var r = percurso.paraCada(Alcance.ATIVOS, "teste", c -> tratados.add(c.valor()));
			assertThat(tratados).as("o 2 é o contexto já ligado: transparente; o 1 não pode ser trocado").containsExactly(2L);
			return r;
		});
		assertThat(resultado.falhas()).isEqualTo(1);
		assertThat(resultado.tratados()).isEqualTo(1);
	}

	/** Um relógio que o teste avança. */
	private static final class RelogioManual extends java.time.Clock {

		java.time.Instant agora = java.time.Instant.parse("2026-11-25T10:00:00Z");

		@Override
		public ZoneId getZone() {
			return UTC;
		}

		@Override
		public java.time.Clock withZone(ZoneId zona) {
			return this;
		}

		@Override
		public java.time.Instant instant() {
			return agora;
		}
	}

	@Test
	void a_falha_que_se_repete_loga_a_pilha_uma_vez_depois_uma_linha_por_10_min_e_avisa_quando_recupera() {
		var relogio = new RelogioManual();
		var limitado = new PercursoDosClientes(JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC))), relogio);
		boolean[] falha = {true};
		Runnable volta = () -> limitado.paraCada(Alcance.ATIVOS, "repetida", c -> {
			if (c.valor() == 2 && falha[0]) {
				throw new IllegalStateException("dado do cliente 2", new IllegalArgumentException("Detail: Key (x)=(segredo)"));
			}
		});
		for (int i = 0; i < 3; i++) {
			volta.run();
		}
		var erros = eventos.list.stream().filter(e -> e.getLevel() == Level.ERROR).toList();
		assertThat(erros).as("3 falhas seguidas, 1 só ERROR").hasSize(1);
		assertThat(erros.getFirst().getThrowableProxy()).isNotNull();
		assertThat(ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(erros.getFirst().getThrowableProxy())).doesNotContain("segredo")
				.doesNotContain("dado do cliente");
		relogio.agora = relogio.agora.plus(java.time.Duration.ofMinutes(10));
		volta.run();
		erros = eventos.list.stream().filter(e -> e.getLevel() == Level.ERROR).toList();
		assertThat(erros).hasSize(2);
		assertThat(erros.getLast().getFormattedMessage()).contains("repetida").contains("cliente 2").contains("3 falha(s)");
		falha[0] = false;
		volta.run();
		assertThat(eventos.list.stream().filter(e -> e.getLevel() == Level.INFO).map(ILoggingEvent::getFormattedMessage).toList())
				.contains("Tarefa repetida: cliente 2 recuperado");
	}
}
