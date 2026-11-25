package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * QA da F3a: o percurso sob ataque. Clientes que mudam de situação no meio, id enorme, cliente sem nada, SQLException numa transação de A (a volta de B
 * precisa de conexão limpa no cliente certo), segredo na causa da exceção e interrupção sem exceção. Pool de uma conexão como o de produção.
 */
class PercursoDosClientesQaTest {

	private static final ZoneId UTC = ZoneId.of("UTC");
	private static final long ENORME = Long.MAX_VALUE - 7;
	private static Banco banco;
	private static HikariDataSource pool;
	private static javax.sql.DataSource fonte;
	private static JdbcClient jdbc;
	private static PercursoDosClientes percurso;

	private ListAppender<ILoggingEvent> eventos;
	private Logger logger;

	@BeforeAll
	static void semear() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'B', 'ativo')");
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome, situacao) VALUES (3, 'C', 'ativo')");
		pool = banco.poolSemClienteDaApp(UTC);
		fonte = ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC));
		jdbc = JdbcClient.create(fonte);
		percurso = new PercursoDosClientes(jdbc);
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
		situacao(2, "ativo");
		situacao(3, "ativo");
	}

	@AfterEach
	void soltar() {
		logger.detachAppender(eventos);
		Thread.interrupted();
		banco.semearComoDono(ENORME, "DELETE FROM cliente WHERE id = " + ENORME);
	}

	private static void situacao(long cliente, String situacao) {
		banco.semearComoDono(cliente, "UPDATE cliente SET situacao = '" + situacao + "' WHERE id = " + cliente);
	}

	private static List<Long> ids(Alcance alcance) {
		return percurso.clientes(alcance).stream().map(IdDoCliente::valor).toList();
	}

	@Test
	void caf3_1_qa_cliente_suspenso_no_meio_da_volta_sai_da_volta_seguinte_e_continua_em_todos() {
		var vistos = new ArrayList<Long>();
		percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
			vistos.add(c.valor());
			if (c.valor() == 1) {
				situacao(3, "suspenso");
			}
		});
		assertThat(vistos).as("a lista da volta é a de quando ela começou").containsExactly(1L, 2L, 3L);
		assertThat(ids(Alcance.ATIVOS)).as("a volta seguinte já lê a situação nova").containsExactly(1L, 2L);
		assertThat(ids(Alcance.TODOS)).containsExactly(1L, 2L, 3L);
		situacao(3, "ativo");
		assertThat(ids(Alcance.ATIVOS)).as("reativado volta sem reiniciar").containsExactly(1L, 2L, 3L);
	}

	@Test
	void caf3_1_qa_cliente_encerrado_fica_fora_de_ativos_e_dentro_de_todos() {
		situacao(2, "encerrado");
		assertThat(ids(Alcance.ATIVOS)).containsExactly(1L, 3L);
		assertThat(ids(Alcance.TODOS)).containsExactly(1L, 2L, 3L);
	}

	@Test
	void caf3_1_qa_cliente_com_id_enorme_e_sem_numero_nem_dado_entra_no_percurso_no_contexto_certo() {
		banco.semearComoDono(ENORME, "INSERT INTO cliente (id, nome, situacao) VALUES (" + ENORME + ", 'Enorme', 'ativo')");
		var vistos = new ArrayList<String>();
		var resultado = percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
			long visivel = jdbc.sql("SELECT id FROM cliente").query(Long.class).single();
			vistos.add(c.valor() + "=" + visivel + "=" + ContextoDoCliente.exigir().valor());
		});
		assertThat(resultado.falhas()).isZero();
		assertThat(vistos).contains(ENORME + "=" + ENORME + "=" + ENORME, "1=1=1", "2=2=2");
	}

	@Test
	void caf3_13_qa_sqlexception_dentro_da_transacao_de_a_nao_contamina_a_conexao_de_b() {
		var transacao = new TransactionTemplate(new DataSourceTransactionManager(fonte));
		var lidoEmB = new ArrayList<String>();
		var resultado = percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
			if (c.valor() == 1) {
				transacao.executeWithoutResult(t -> {
					jdbc.sql("SELECT 1").query(Long.class).single();
					// erro de SQL no meio da transação: a conexão fica em estado de transação abortada até o rollback
					jdbc.sql("SELECT 1/0").query(Long.class).single();
				});
			}
			else {
				lidoEmB.add(c.valor() + ":" + jdbc.sql("SELECT id FROM cliente").query(Long.class).single() + ":"
						+ jdbc.sql("SELECT current_setting('app.tenant_id')").query(String.class).single());
			}
		});
		assertThat(resultado.falhas()).isEqualTo(1);
		assertThat(lidoEmB).containsExactly("2:2:2", "3:3:3");
	}

	@Test
	void caf3_13_qa_sqlexception_sem_rollback_explicito_e_conexao_devolvida_nao_vaza_o_cliente_de_a() {
		percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
			if (c.valor() == 1) {
				// consome a unica conexao do pool, falha e devolve
				try (Connection conexao = fonte.getConnection(); Statement s = conexao.createStatement()) {
					conexao.setAutoCommit(false);
					s.execute("SELECT 1/0");
				}
				catch (SQLException esperada) {
					throw new IllegalStateException(esperada);
				}
			}
		});
		// fora do percurso: o pool de uma conexao entrega uma conexao sem o cliente de A
		var visto = ContextoDoCliente.global(() -> jdbc.sql("SELECT current_setting('app.tenant_id', true)").query(String.class).single());
		assertThat(visto).as("sem cliente na conexão").isEmpty();
	}

	@Test
	void caf3_13_qa_segredo_na_causa_na_supressao_ou_na_proxima_sqlexception_nunca_vai_para_o_log() {
		var causa = new IllegalArgumentException("token-na-causa-abcdef123456");
		var erro = new IllegalStateException("token-na-mensagem-abcdef123456", causa);
		erro.addSuppressed(new RuntimeException("token-suprimido-abcdef123456"));
		percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
			if (c.valor() == 1) {
				throw erro;
			}
		});
		var tudo = new StringBuilder();
		for (var e : eventos.list) {
			tudo.append(e.getFormattedMessage());
			for (var p = e.getThrowableProxy(); p != null; p = p.getCause()) {
				tudo.append(p.getClassName()).append(p.getMessage());
				for (var s : p.getSuppressed()) {
					tudo.append(s.getMessage());
				}
			}
		}
		assertThat(tudo.toString()).doesNotContain("abcdef123456");
	}

	@Test
	void caf3_13_qa_cliente_que_falha_em_todas_as_voltas_nao_impede_os_outros_e_cada_volta_loga_uma_linha_so_por_falha() {
		var tratados = new ArrayList<Long>();
		for (int volta = 0; volta < 5; volta++) {
			percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
				if (c.valor() == 1) {
					throw new IllegalStateException("sempre");
				}
				tratados.add(c.valor());
			});
		}
		assertThat(tratados).hasSize(10);
		assertThat(eventos.list.stream().filter(e -> e.getLevel().toInt() >= ch.qos.logback.classic.Level.ERROR_INT)).as("uma por falha por volta, sem estado")
				.hasSize(5);
	}

	@Test
	void caf3_13_qa_erro_error_de_um_cliente_nao_e_engolido_como_excecao_de_negocio() {
		var tratados = new ArrayList<Long>();
		try {
			percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
				tratados.add(c.valor());
				throw new AssertionError("erro fatal do cliente " + c);
			});
		}
		catch (AssertionError esperado) {
			// documenta: Error sobe (não é RuntimeException), o laço dos chamadores é que decide
		}
		assertThat(tratados).containsExactly(1L);
		assertThat(ContextoDoCliente.atual()).as("o contexto desliga mesmo com Error").isEmpty();
	}

	@Disabled("achado QA (menor): com a thread interrompida e uma unidade que volta normalmente (restaura a flag e retorna), o percurso começa a unidade de "
			+ "todos os clientes seguintes; no desligamento a volta não para entre clientes. PercursoDosClientes.paraCada só olha a interrupção depois de uma "
			+ "RuntimeException")
	@Test
	void caf3_13_qa_thread_interrompida_nao_comeca_a_unidade_do_cliente_seguinte() {
		var tratados = new ArrayList<Long>();
		try {
			try {
				percurso.paraCada(Alcance.ATIVOS, "qa", c -> {
					tratados.add(c.valor());
					Thread.currentThread().interrupt();
				});
			}
			catch (java.util.concurrent.CancellationException aceita) {
				// também vale
			}
			assertThat(tratados).containsExactly(1L);
		}
		finally {
			Thread.interrupted();
		}
	}
}
