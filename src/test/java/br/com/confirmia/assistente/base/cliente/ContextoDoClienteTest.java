package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.ZoneId;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * O contexto do cliente (spec F2a, D3 e D4): ScopedValue, aninhamento, transação do Spring, propagação entre threads e o cliente da instalação
 * conferido na subida. Sem Spring: o pool de uma conexão real é montado como em produção (Hikari, borda, ClienteNaConexao).
 */
class ContextoDoClienteTest {

	private static final ZoneId UTC = ZoneId.of("UTC");

	private static final IdDoCliente A = new IdDoCliente(1);
	private static final IdDoCliente B = new IdDoCliente(2);

	private Banco banco;
	private HikariDataSource pool;
	private JdbcClient jdbc;
	private TransactionTemplate transacao;

	@BeforeEach
	void montar() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(1, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('a', 'da-a', now())");
		banco.semearComoDono(2, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('b', 'da-b', now())");
		pool = banco.poolSemClienteDaApp(UTC);
		var fonte = ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC));
		jdbc = JdbcClient.create(fonte);
		transacao = new TransactionTemplate(new DataSourceTransactionManager(fonte));
	}

	@AfterEach
	void fechar() {
		pool.close();
	}

	private String apelido() {
		return jdbc.sql("SELECT apelido FROM numero").query(String.class).single();
	}

	@Test
	void caf2_8_o_contexto_liga_so_dentro_e_nada_vaza_depois() {
		assertThat(ContextoDoCliente.atual()).isEmpty();
		assertThatThrownBy(ContextoDoCliente::exigir).isInstanceOf(SemClienteNoContexto.class);
		ContextoDoCliente.executar(A, () -> {
			assertThat(ContextoDoCliente.atual()).contains(A);
			assertThat(ContextoDoCliente.exigir()).isEqualTo(A);
		});
		assertThat(ContextoDoCliente.atual()).isEmpty();
		assertThat(ContextoDoCliente.executar(A, () -> 42)).isEqualTo(42);
	}

	@Test
	void caf2_8_aninhar_outro_cliente_lanca_e_o_mesmo_cliente_e_transparente() {
		ContextoDoCliente.executar(A, () -> {
			assertThatThrownBy(() -> ContextoDoCliente.executar(B, () -> "x")).isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("Já há um cliente");
			assertThat(ContextoDoCliente.executar(A, () -> "mesmo")).isEqualTo("mesmo");
			// o global dentro de um contexto roda nele (as tabelas globais não se importam com o cliente)
			assertThat(ContextoDoCliente.global(() -> ContextoDoCliente.atual())).contains(A);
		});
		ContextoDoCliente.global(() -> {
			assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> "x")).isInstanceOf(IllegalStateException.class);
			return null;
		});
	}

	@Test
	void caf2_8_trocar_de_cliente_com_transacao_aberta_lanca() {
		ContextoDoCliente.executar(A, () -> transacao.executeWithoutResult(status -> {
			assertThat(apelido()).isEqualTo("da-a");
			assertThatThrownBy(() -> ContextoDoCliente.executar(B, () -> apelido())).isInstanceOf(IllegalStateException.class);
		}));
		// transação aberta por fora, sem cliente nenhum no contexto: ligar um cliente agora é trocar no meio dela
		var porFora = new TransactionTemplate(new DataSourceTransactionManager(banco.comoAppDoCliente(1)));
		porFora.executeWithoutResult(status -> assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> "x")).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("transação"));
	}

	@Test
	void caf2_8_dentro_da_transacao_a_conexao_fica_presa_ao_cliente() {
		String lido = ContextoDoCliente.executar(B, () -> transacao.execute(status -> {
			String a = apelido();
			String valor = jdbc.sql("SELECT current_setting('app.tenant_id', true)").query(String.class).single();
			return a + "/" + valor;
		}));
		assertThat(lido).isEqualTo("da-b/2");
	}

	@Test
	void caf2_8_a_excecao_verificada_sai_como_ela_e() {
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, (Callable<Void>) () -> {
			throw new IOException("disco");
		})).isInstanceOf(IOException.class).hasMessage("disco");
		assertThat(ContextoDoCliente.atual()).isEmpty();
	}

	@Test
	void caf2_8_thread_virtual_com_propagar_roda_no_cliente_de_quem_entregou() throws Exception {
		var visto = new AtomicReference<String>();
		ContextoDoCliente.executar(B, () -> {
			Thread t = Thread.ofVirtual().start(ContextoDoCliente.propagar(() -> visto.set(apelido())));
			try {
				t.join();
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		assertThat(visto.get()).isEqualTo("da-b");
	}

	@Test
	void caf2_8_sem_propagar_a_thread_virtual_falha_fechada() throws Exception {
		var falha = new AtomicReference<Throwable>();
		ContextoDoCliente.executar(B, () -> {
			Thread t = Thread.ofVirtual().start(() -> {
				try {
					apelido();
				}
				catch (Throwable erro) {
					falha.set(erro);
				}
			});
			try {
				t.join();
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		assertThat(falha.get()).hasRootCauseInstanceOf(SemClienteNoContexto.class);
	}

	@Test
	void caf2_8_executor_com_callable_propagado_e_threads_de_clientes_diferentes_nao_se_misturam() throws Exception {
		try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
			var daA = ContextoDoCliente.executar(A, () -> executor.submit(ContextoDoCliente.propagar(() -> apelido())));
			var daB = ContextoDoCliente.executar(B, () -> executor.submit(ContextoDoCliente.propagar(() -> apelido())));
			assertThat(daA.get()).isEqualTo("da-a");
			assertThat(daB.get()).isEqualTo("da-b");
			var semPropagar = executor.submit(() -> apelido());
			assertThatThrownBy(semPropagar::get).isInstanceOf(ExecutionException.class).hasRootCauseInstanceOf(SemClienteNoContexto.class);
		}
	}

	@Test
	void o_id_do_cliente_e_sempre_positivo() {
		assertThatThrownBy(() -> new IdDoCliente(0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new IdDoCliente(-3)).isInstanceOf(IllegalArgumentException.class);
	}

	// --- o cliente da instalação (CAF2.14) ---

	private void conferir(String valor) {
		var ambiente = new MockEnvironment();
		if (valor != null) {
			ambiente.setProperty(ClienteDaInstalacao.CHAVE, valor);
		}
		new ConferenciaDoClienteDaInstalacao(jdbc, new ClienteDaInstalacao(ambiente)).conferir();
	}

	@Test
	void caf2_14_o_cliente_da_instalacao_padrao_e_o_1_e_precisa_existir_e_estar_ativo() {
		conferir(null);
		conferir("1");
		conferir("2");
		assertThatThrownBy(() -> conferir("99")).isInstanceOf(IllegalStateException.class).hasMessageContaining("assistente.cliente-da-instalacao")
				.hasMessageContaining("99").hasMessageContaining("não existe");
	}

	@Test
	void caf2_14_cliente_suspenso_ou_encerrado_derruba_a_subida() {
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome, situacao) VALUES (3, 'S', 'suspenso')");
		banco.semearComoDono(4, "INSERT INTO cliente (id, nome, situacao) VALUES (4, 'E', 'encerrado')");
		assertThatThrownBy(() -> conferir("3")).isInstanceOf(IllegalStateException.class).hasMessageContaining("suspenso")
				.hasMessageContaining("precisa estar ativo");
		assertThatThrownBy(() -> conferir("4")).isInstanceOf(IllegalStateException.class).hasMessageContaining("encerrado");
	}

	@Test
	void caf2_14_valor_invalido_na_propriedade_derruba_a_subida() {
		for (String invalido : new String[]{"abc", "0", "-1", "", "1.5"}) {
			if (invalido.isEmpty()) {
				continue;
			}
			assertThatThrownBy(() -> new ClienteDaInstalacao(new MockEnvironment().withProperty(ClienteDaInstalacao.CHAVE, invalido)))
					.as(invalido).isInstanceOf(IllegalStateException.class).hasMessageContaining(ClienteDaInstalacao.CHAVE);
		}
	}
}
