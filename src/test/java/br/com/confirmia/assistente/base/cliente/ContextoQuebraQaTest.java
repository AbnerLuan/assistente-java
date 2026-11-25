package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * QA da F2a: o contexto do cliente e a conexão do pool sob abuso. Pool de UMA conexão real (como a produção): exceção no meio da transação e reuso,
 * aninhamento, thread criada por biblioteca sem {@code propagar}, reuso de thread de executor, fechar a conexão duas vezes e dois clientes em
 * paralelo. Regra: o que não tem contexto falha fechado ({@link SemClienteNoContexto}); nunca devolve linha de outro cliente.
 */
class ContextoQuebraQaTest {

	private static final ZoneId UTC = ZoneId.of("UTC");
	private static final IdDoCliente A = new IdDoCliente(1);
	private static final IdDoCliente B = new IdDoCliente(2);

	private Banco banco;
	private HikariDataSource pool;
	private DataSource fonte;
	private JdbcClient jdbc;
	private TransactionTemplate transacao;

	@BeforeEach
	void montar() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(1, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('a', 'da-a', now())");
		banco.semearComoDono(2, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('b', 'da-b', now())");
		pool = banco.poolSemClienteDaApp(UTC);
		pool.setConnectionTimeout(5_000);
		fonte = ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC));
		jdbc = JdbcClient.create(fonte);
		transacao = new TransactionTemplate(new DataSourceTransactionManager(fonte));
	}

	@AfterEach
	void fechar() {
		pool.close();
	}

	private List<String> apelidos() {
		return jdbc.sql("SELECT apelido FROM numero ORDER BY id").query(String.class).list();
	}

	private String valorNaConexao(Connection c) throws SQLException {
		try (Statement s = c.createStatement(); var rs = s.executeQuery("SELECT current_setting('app.tenant_id', true)")) {
			rs.next();
			return rs.getString(1);
		}
	}

	// ---- exceção no meio da transação e reuso da conexão ----

	@Test
	void qa_excecao_no_meio_da_transacao_de_a_e_reuso_da_conexao_por_b() {
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> transacao.execute(status -> {
			assertThat(apelidos()).containsExactly("da-a");
			jdbc.sql("UPDATE numero SET apelido = 'mudou-na-tx'").update();
			jdbc.sql("SELECT 1/0").query().singleValue();
			return null;
		}))).isInstanceOf(RuntimeException.class);
		// a transação desfez; a conexão única volta para B: só B, e nada do que A fez
		assertThat(ContextoDoCliente.executar(B, () -> apelidos())).containsExactly("da-b");
		assertThat(ContextoDoCliente.executar(A, () -> apelidos())).containsExactly("da-a");
		assertThat(ContextoDoCliente.global(() -> apelidos())).isEmpty();
	}

	@Test
	void qa_excecao_de_negocio_depois_do_commit_parcial_nao_deixa_cliente_na_conexao() throws Exception {
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> transacao.execute(status -> {
			apelidos();
			throw new IllegalStateException("falha de negócio");
		}))).isInstanceOf(IllegalStateException.class);
		// sem passar pelo ClienteNaConexao: a conexão crua do pool não pode ter ficado com o cliente A
		try (Connection crua = pool.getConnection()) {
			assertThat(valorNaConexao(crua)).isIn("", null);
		}
	}

	@Test
	void qa_conexao_devolvida_no_meio_de_transacao_aberta_sem_commit_nem_rollback() throws Exception {
		ContextoDoCliente.executar(A, () -> {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
				c.setAutoCommit(false);
				s.executeUpdate("UPDATE numero SET apelido = 'sem-commit'");
				// fecha sem commit nem rollback: o pool desfaz
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
		assertThat(ContextoDoCliente.executar(B, () -> apelidos())).containsExactly("da-b");
		assertThat(ContextoDoCliente.executar(A, () -> apelidos())).containsExactly("da-a");
	}

	@Test
	void qa_fechar_a_conexao_de_a_duas_vezes_nao_zera_nem_toca_a_conexao_ja_entregue_a_b() throws Exception {
		Connection velha = ContextoDoCliente.executar(A, () -> {
			try {
				return fonte.getConnection();
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
		velha.close();
		ContextoDoCliente.executar(B, () -> {
			try (Connection de_b = fonte.getConnection()) {
				velha.close(); // segunda vez, depois de a mesma conexão física ter ido para B
				assertThat(valorNaConexao(de_b)).isEqualTo("2");
				assertThatThrownBy(() -> velha.createStatement()).isInstanceOf(SQLException.class);
				assertThat(valorNaConexao(de_b)).isEqualTo("2");
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
	}

	@Test
	void qa_conexao_velha_de_a_guardada_por_um_codigo_descuidado_nao_le_depois_que_b_entrou() throws Exception {
		Connection velha = ContextoDoCliente.executar(A, () -> {
			try {
				return fonte.getConnection();
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
		velha.close();
		ContextoDoCliente.executar(B, () -> {
			try (Connection de_b = fonte.getConnection()) {
				assertThatThrownBy(() -> {
					try (Statement s = velha.createStatement()) {
						s.executeQuery("SELECT apelido FROM numero");
					}
				}).isInstanceOf(SQLException.class);
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
	}

	// ---- aninhamento ----

	@Test
	void qa_global_dentro_de_cliente_roda_no_cliente_e_nao_ve_os_outros() {
		// decisão registrada (pendencias.md): global() dentro de um contexto ligado roda nele. O que não pode: ver mais que o cliente
		assertThat(ContextoDoCliente.executar(A, () -> ContextoDoCliente.global(() -> apelidos()))).containsExactly("da-a");
		assertThat(ContextoDoCliente.executar(B, () -> ContextoDoCliente.global(() -> apelidos()))).containsExactly("da-b");
		assertThat(ContextoDoCliente.executar(A, () -> ContextoDoCliente.global(() -> ContextoDoCliente.atual().orElseThrow()))).isEqualTo(A);
	}

	@Test
	void qa_cliente_dentro_de_global_e_erro_e_nao_vira_o_cliente() {
		assertThatThrownBy(() -> ContextoDoCliente.global(() -> ContextoDoCliente.executar(A, () -> apelidos()))).isInstanceOf(IllegalStateException.class);
		assertThat(ContextoDoCliente.global(() -> ContextoDoCliente.atual())).isEmpty();
	}

	@Test
	void qa_outro_cliente_aninhado_e_erro_mesmo_dentro_de_um_global_aninhado_em_a() {
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> ContextoDoCliente.global(() -> ContextoDoCliente.executar(B, () -> apelidos()))))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void qa_o_mesmo_cliente_aninhado_dentro_de_transacao_reusa_a_conexao_sem_perder_o_cliente() {
		List<String> lidos = ContextoDoCliente.executar(A, () -> transacao.execute(status -> {
			var primeira = apelidos();
			var interna = ContextoDoCliente.executar(A, () -> apelidos());
			assertThat(interna).isEqualTo(primeira);
			return ContextoDoCliente.global(() -> apelidos());
		}));
		assertThat(lidos).containsExactly("da-a");
	}

	@Test
	void qa_transacao_aberta_sem_contexto_falha_fechado_e_nao_vaza_a_conexao_do_pool() {
		for (int i = 0; i < 6; i++) {
			assertThatThrownBy(() -> transacao.execute(status -> apelidos())).hasRootCauseInstanceOf(SemClienteNoContexto.class);
		}
		// pool de uma conexão: se alguma volta vazasse a conexão, a próxima retirada estouraria o connectionTimeout de 5 s
		assertThat(ContextoDoCliente.executar(A, () -> apelidos())).containsExactly("da-a");
		assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
	}

	@Test
	void qa_abrir_transacao_do_spring_antes_de_ligar_o_cliente_falha_fechado_ja_na_abertura() {
		// a transação abre a conexão ao começar: sem cliente, a retirada recusa antes de o cliente poder ser ligado dentro dela
		assertThatThrownBy(() -> transacao.execute(status -> ContextoDoCliente.executar(A, () -> apelidos())))
				.hasRootCauseInstanceOf(SemClienteNoContexto.class);
		assertThat(ContextoDoCliente.executar(A, () -> apelidos())).containsExactly("da-a");
	}

	// ---- threads que não herdam o contexto ----

	@Test
	void qa_completable_future_supply_async_sem_executor_falha_fechado() {
		ContextoDoCliente.executar(A, () -> {
			var futuro = CompletableFuture.supplyAsync(() -> apelidos());
			assertThatThrownBy(() -> futuro.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.hasRootCauseInstanceOf(SemClienteNoContexto.class);
			return null;
		});
	}

	@Test
	void qa_completable_future_com_propaga_le_so_o_cliente_de_quem_entregou() throws Exception {
		var lido = ContextoDoCliente.executar(A, () -> CompletableFuture.supplyAsync(Propaga.supply(() -> apelidos())));
		assertThat(lido.get(10, TimeUnit.SECONDS)).containsExactly("da-a");
		var lidoB = ContextoDoCliente.executar(B, () -> CompletableFuture.supplyAsync(Propaga.supply(() -> apelidos())));
		assertThat(lidoB.get(10, TimeUnit.SECONDS)).containsExactly("da-b");
	}

	@Test
	void qa_parallel_stream_nunca_devolve_dado_de_outro_cliente_e_as_threads_sem_contexto_falham_fechado() {
		ContextoDoCliente.executar(A, () -> {
			var resultados = new java.util.concurrent.ConcurrentLinkedQueue<Object>();
			try {
				IntStream.range(0, 40).parallel().forEach(i -> {
					try {
						resultados.add(apelidos());
					}
					catch (RuntimeException erro) {
						resultados.add(erro);
					}
				});
			}
			catch (RuntimeException ignorada) {
				// a propagação da exceção de uma tarefa é aceitável
			}
			for (Object r : resultados) {
				if (r instanceof RuntimeException erro) {
					assertThat(erro).hasRootCauseInstanceOf(SemClienteNoContexto.class);
				}
				else {
					assertThat(r).isEqualTo(List.of("da-a"));
				}
			}
			return null;
		});
	}

	@Test
	void qa_thread_virtual_e_de_plataforma_criadas_sem_propagar_falham_fechado() throws Exception {
		var falhas = new AtomicReference<Throwable>();
		var falhasPlataforma = new AtomicReference<Throwable>();
		ContextoDoCliente.executar(A, () -> {
			try {
				var virtual = Thread.ofVirtual().start(() -> {
					try {
						apelidos();
					}
					catch (Throwable t) {
						falhas.set(t);
					}
				});
				var plataforma = Thread.ofPlatform().start(() -> {
					try {
						apelidos();
					}
					catch (Throwable t) {
						falhasPlataforma.set(t);
					}
				});
				virtual.join();
				plataforma.join();
			}
			catch (InterruptedException erro) {
				throw new IllegalStateException(erro);
			}
			return null;
		});
		assertThat(falhas.get()).hasRootCauseInstanceOf(SemClienteNoContexto.class);
		assertThat(falhasPlataforma.get()).hasRootCauseInstanceOf(SemClienteNoContexto.class);
	}

	@Test
	void qa_thread_de_executor_reaproveitada_nao_herda_o_cliente_da_tarefa_anterior() throws Exception {
		ExecutorService unica = Executors.newSingleThreadExecutor();
		try {
			var comA = ContextoDoCliente.executar(A, () -> unica.submit(Propaga.call(() -> apelidos())));
			assertThat(comA.get(10, TimeUnit.SECONDS)).containsExactly("da-a");
			// a mesma thread, agora com uma tarefa sem propagar: não pode sobrar o A da anterior
			var semContexto = unica.submit(() -> apelidos());
			assertThatThrownBy(() -> semContexto.get(10, TimeUnit.SECONDS)).hasRootCauseInstanceOf(SemClienteNoContexto.class);
			var comB = ContextoDoCliente.executar(B, () -> unica.submit(Propaga.call(() -> apelidos())));
			assertThat(comB.get(10, TimeUnit.SECONDS)).containsExactly("da-b");
		}
		finally {
			unica.shutdownNow();
		}
	}

	@Test
	void qa_tarefa_propagada_roda_depois_de_o_contexto_de_quem_entregou_terminar_e_segue_no_cliente_dele() throws Exception {
		var liberar = new CountDownLatch(1);
		ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
		try {
			var tarefa = ContextoDoCliente.executar(A, () -> executor.submit(Propaga.call(() -> {
				liberar.await();
				return apelidos();
			})));
			// o contexto de A já acabou aqui; a tarefa solta depois e continua sendo de A (e só A)
			assertThat(ContextoDoCliente.atual()).isEmpty();
			liberar.countDown();
			assertThat(tarefa.get(10, TimeUnit.SECONDS)).containsExactly("da-a");
		}
		finally {
			executor.shutdownNow();
		}
	}

	@Test
	void qa_propagar_a_partir_de_global_leva_o_global_e_nao_um_cliente() throws Exception {
		var lido = ContextoDoCliente.global(() -> {
			try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
				return executor.submit(Propaga.call(() -> apelidos())).get(10, TimeUnit.SECONDS);
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		});
		assertThat(lido).isEmpty();
	}

	// ---- concorrência ----

	@Test
	void qa_dois_clientes_em_paralelo_no_mesmo_pool_de_uma_conexao_nunca_se_misturam() throws Exception {
		int voltas = 150;
		var erros = new ArrayList<String>();
		var fim = new CountDownLatch(2);
		var largada = new CountDownLatch(1);
		Runnable doA = laco(A, "da-a", voltas, largada, fim, erros);
		Runnable doB = laco(B, "da-b", voltas, largada, fim, erros);
		Thread.ofVirtual().start(doA);
		Thread.ofVirtual().start(doB);
		largada.countDown();
		assertThat(fim.await(60, TimeUnit.SECONDS)).isTrue();
		synchronized (erros) {
			assertThat(erros).isEmpty();
		}
	}

	private Runnable laco(IdDoCliente cliente, String esperado, int voltas, CountDownLatch largada, CountDownLatch fim, List<String> erros) {
		return () -> {
			try {
				largada.await();
				ContextoDoCliente.executar(cliente, () -> {
					for (int i = 0; i < voltas; i++) {
						// alterna leitura solta e transação: as duas formas de retirar a conexão
						List<String> lidos = i % 2 == 0 ? apelidos() : transacao.execute(status -> {
							var primeira = apelidos();
							Thread.yield();
							var segunda = apelidos();
							return primeira.equals(segunda) ? primeira : List.of("MUDOU-NA-TRANSACAO");
						});
						if (!lidos.equals(List.of(esperado))) {
							synchronized (erros) {
								erros.add(cliente + " leu " + lidos + " na volta " + i);
							}
						}
					}
				});
			}
			catch (Throwable erro) {
				synchronized (erros) {
					erros.add(cliente + " falhou: " + erro);
				}
			}
			finally {
				fim.countDown();
			}
		};
	}

	@Test
	void qa_cliente_ligado_numa_thread_nao_aparece_em_outra_ao_mesmo_tempo() throws Exception {
		var visto = new AtomicReference<java.util.Optional<IdDoCliente>>();
		ContextoDoCliente.executar(A, () -> {
			try {
				Thread t = Thread.ofVirtual().start(() -> visto.set(ContextoDoCliente.atual()));
				t.join();
			}
			catch (InterruptedException erro) {
				throw new IllegalStateException(erro);
			}
			return null;
		});
		assertThat(visto.get()).isEmpty();
	}
}
