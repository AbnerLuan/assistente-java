package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F4a (CAF4.2 e CAF4.3): o cliente contra a camada da equipe pelo pool de produção. O cliente nunca lê {@code equipe.*}, uma conexão devolvida pela camada
 * nunca chega aberta a um pedido de cliente, nem sob concorrência, e o alcance do desvio 1 (cliente provisório do pedido) fica registrado.
 */
class CamadaViaPoolQaTest {

	private static final ZoneId UTC = ZoneId.of("UTC");
	private static final IdDoCliente A = new IdDoCliente(1);
	private static final IdDoCliente B = new IdDoCliente(2);

	private HikariDataSource pool;
	private DataSource fonte;

	@BeforeEach
	void montar() throws SQLException {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		try (Connection c = banco.comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute(
					"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('ana', 'Ana', 'h', 'equipe', now(), now())");
		}
		pool = banco.poolSemClienteDaApp(UTC);
		pool.setMaximumPoolSize(4);
		fonte = ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC));
	}

	@AfterEach
	void fechar() {
		pool.close();
	}

	private long membros() {
		try (Connection c = fonte.getConnection(); var s = c.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM equipe.membro")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private String camada() {
		try (Connection c = fonte.getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT coalesce(current_setting('app.camada', true), '-')")) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void caf4_2_o_cliente_b_pelo_pool_de_producao_le_zero_linhas_da_camada_e_nao_escreve() throws Exception {
		assertThat(ContextoDoCliente.executar(B, this::membros)).isZero();
		assertThat(ContextoDoCliente.executar(A, this::membros)).isZero();
		assertThat(ContextoDoCliente.global(this::membros)).isZero();
		assertThat(ContextoDoCliente.naCamadaDaEquipe(this::membros)).isEqualTo(1);
		ContextoDoCliente.executar(B, () -> {
			try (Connection c = fonte.getConnection(); var s = c.createStatement()) {
				assertThatThrownBy(() -> s.execute("INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) "
						+ "VALUES ('b.intruso', 'I', 'h', 'equipe', now(), now())")).hasMessageContaining("row-level security");
				assertThat(s.executeUpdate("UPDATE equipe.membro SET nome = 'x'")).isZero();
				assertThat(s.executeUpdate("UPDATE equipe.membro SET papel = 'dono'")).isZero();
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
		assertThat(ContextoDoCliente.naCamadaDaEquipe(this::membros)).isEqualTo(1);
	}

	@Test
	void caf4_3_set_config_da_camada_feito_pelo_cliente_nao_passa_para_o_proximo_pedido_nem_para_o_cliente_seguinte() throws Exception {
		// LIMITAÇÃO CONHECIDA (igual a app.tenant_id desde a F2): quem executa SQL arbitrário na conexão do cliente consegue abrir a chave; o banco não a impede.
		// O que a F4a promete é que a chave nunca sobrevive à devolução da conexão: a próxima retirada a sobrescreve e a devolução a zera.
		long dentro = ContextoDoCliente.executar(B, () -> {
			try (Connection c = fonte.getConnection(); var s = c.createStatement()) {
				s.execute("select set_config('app.camada', 'equipe', false)");
				try (var rs = s.executeQuery("SELECT count(*) FROM equipe.membro")) {
					rs.next();
					return rs.getLong(1);
				}
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
		assertThat(dentro).as("registro: o SQL do cliente abre a chave na própria conexão (não é barrado pelo papel)").isEqualTo(1);
		for (int i = 0; i < 20; i++) {
			assertThat(ContextoDoCliente.executar(i % 2 == 0 ? B : A, this::membros)).as("pedido %d seguinte", i).isZero();
			assertThat(ContextoDoCliente.executar(B, this::camada)).isEqualTo("");
		}
	}

	@Test
	void caf4_3_sob_concorrencia_o_cliente_nunca_ve_a_camada_e_a_camada_sempre_ve() throws Exception {
		int threads = 12;
		var pool2 = Executors.newFixedThreadPool(threads);
		var vazou = new AtomicInteger();
		var faltou = new AtomicInteger();
		var erros = new ArrayList<Throwable>();
		try {
			var largada = new CountDownLatch(1);
			var tarefas = new ArrayList<java.util.concurrent.Future<?>>();
			for (int t = 0; t < threads; t++) {
				final int n = t;
				tarefas.add(pool2.submit(() -> {
					largada.await();
					for (int i = 0; i < 60; i++) {
						switch ((n + i) % 3) {
							case 0 -> {
								if (ContextoDoCliente.executar(i % 2 == 0 ? A : B, this::membros) != 0) {
									vazou.incrementAndGet();
								}
							}
							case 1 -> {
								if (ContextoDoCliente.naCamadaDaEquipe(this::membros) != 1) {
									faltou.incrementAndGet();
								}
							}
							default -> {
								if (ContextoDoCliente.global(this::membros) != 0) {
									vazou.incrementAndGet();
								}
							}
						}
					}
					return null;
				}));
			}
			largada.countDown();
			for (var f : tarefas) {
				try {
					f.get();
				}
				catch (Exception erro) {
					erros.add(erro);
				}
			}
		}
		finally {
			pool2.shutdownNow();
		}
		assertThat(erros).isEmpty();
		assertThat(vazou.get()).as("pedidos de cliente que leram a camada").isZero();
		assertThat(faltou.get()).as("leituras da camada que não a viram").isZero();
	}

	// --- desvio 1: o alcance do cliente provisório do pedido ---

	@Test
	void caf4_3_cliente_ligado_de_proposito_nunca_abre_a_camada_mas_o_provisorio_do_pedido_abre_REGISTRO_DO_DESVIO_1() {
		assertThatThrownBy(() -> ContextoDoCliente.executar(B, () -> ContextoDoCliente.naCamadaDaEquipe(() -> 1))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.naRota(B, () -> ContextoDoCliente.naCamadaDaEquipe(() -> 1))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.global(() -> ContextoDoCliente.naCamadaDaEquipe(() -> 1))).isInstanceOf(IllegalStateException.class);
		// o provisório (o que o filtro liga do token de B): a camada abre. Quem decide que uma rota de B não chega aqui é só o ArchUnit (CamadaDaEquipeNoFonteTest)
		assertThat(ContextoDoCliente.doPedido(B, () -> ContextoDoCliente.naCamadaDaEquipe(this::membros))).isEqualTo(1);
		// e de dentro da camada aberta a partir do provisório o caminho explícito entra em QUALQUER cliente: o alcance do desvio
		assertThat(ContextoDoCliente.doPedido(B, () -> ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(A, this::membros))))
				.isZero();
		// ao sair, o pedido de B volta a ser de B e fechado para a camada
		assertThat(ContextoDoCliente.doPedido(B, () -> {
			ContextoDoCliente.naCamadaDaEquipe(this::membros);
			return membros();
		})).isZero();
	}

	@Test
	void caf4_3_a_camada_aberta_por_um_pedido_provisorio_nao_vaza_para_a_thread_virtual_sem_propagar() throws Exception {
		var resultado = new java.util.concurrent.atomic.AtomicReference<Object>();
		ContextoDoCliente.doPedido(B, () -> ContextoDoCliente.naCamadaDaEquipe(() -> {
			Thread t = Thread.ofVirtual().start(() -> {
				try {
					resultado.set(membros());
				}
				catch (RuntimeException falha) {
					resultado.set(falha.getClass().getSimpleName());
				}
			});
			t.join();
			return null;
		}));
		assertThat(resultado.get()).as("sem propagar, a thread filha não tem contexto: falha fechada").isNotEqualTo(1L);
	}
}
