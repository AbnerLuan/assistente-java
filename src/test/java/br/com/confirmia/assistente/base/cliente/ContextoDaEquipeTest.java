package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * O contexto da equipe (spec F4, F4a, D3, CAF4.3): pool de UMA conexão real; camada, cliente A, camada, global, cliente B conferindo as duas chaves; as regras de
 * aninhamento; a transação aberta; a thread virtual com {@code propagar}.
 */
class ContextoDaEquipeTest {

	private static final ZoneId UTC = ZoneId.of("UTC");
	private static final IdDoCliente A = new IdDoCliente(1);
	private static final IdDoCliente B = new IdDoCliente(2);
	private static final SessaoDaEquipe MEMBRO = SessaoDaEquipe.propria(7, "ana", PapelDaEquipe.EQUIPE);
	private static final SessaoDaEquipe COM_ACESSO = new SessaoDaEquipe(7, "ana", PapelDaEquipe.EQUIPE, 3L, ModoDeAcesso.VER);

	private HikariDataSource pool;
	private DataSource fonte;

	@BeforeEach
	void montar() {
		var banco = PostgresDeTeste.migrado();
		pool = banco.poolSemClienteDaApp(UTC);
		fonte = ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC));
	}

	@AfterEach
	void fechar() {
		pool.close();
	}

	/** {@code tenant|camada} como a conexão entregue os vê. */
	private String chaves() {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT current_setting('app.tenant_id', true) || '|' || current_setting('app.camada', true)")) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private String chavesDaConexaoCrua() throws SQLException {
		try (Connection c = pool.getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery(
						"SELECT coalesce(current_setting('app.tenant_id', true), '-') || '|' || coalesce(current_setting('app.camada', true), '-')")) {
			rs.next();
			return rs.getString(1);
		}
	}

	@Test
	void caf4_3_a_sequencia_camada_cliente_camada_global_cliente_nunca_deixa_a_chave_anterior_na_conexao() throws Exception {
		assertThat(pool.getMaximumPoolSize()).isEqualTo(1);
		assertThat(ContextoDoCliente.naCamadaDaEquipe(this::chaves)).isEqualTo("|equipe");
		// a conexão voltou ao pool com as duas chaves zeradas
		assertThat(chavesDaConexaoCrua()).isEqualTo("|");
		assertThat(ContextoDoCliente.executar(A, this::chaves)).isEqualTo("1|");
		assertThat(ContextoDoCliente.naCamadaDaEquipe(this::chaves)).isEqualTo("|equipe");
		assertThat(ContextoDoCliente.global(this::chaves)).isEqualTo("|");
		assertThat(ContextoDoCliente.executar(B, this::chaves)).isEqualTo("2|");
	}

	@Test
	void caf4_3_a_retirada_sobrescreve_as_duas_chaves_mesmo_com_a_camada_esquecida_na_conexao() throws Exception {
		try (Connection crua = pool.getConnection(); Statement s = crua.createStatement()) {
			// o que um erro grave deixaria: a camada aberta e um cliente na conexão devolvida ao pool
			s.execute("select set_config('app.camada', 'equipe', false), set_config('app.tenant_id', '9', false)");
		}
		assertThat(ContextoDoCliente.executar(A, this::chaves)).as("o pedido de cliente nunca chega com a camada aberta").isEqualTo("1|");
		try (Connection crua = pool.getConnection(); Statement s = crua.createStatement()) {
			s.execute("select set_config('app.camada', 'equipe', false)");
		}
		assertThat(ContextoDoCliente.global(this::chaves)).isEqualTo("|");
	}

	@Test
	void caf4_3_dentro_da_camada_entrarNoCliente_roda_no_cliente_e_ao_sair_volta_a_camada() {
		var dentro = new AtomicReference<String>();
		var depois = new AtomicReference<String>();
		ContextoDoCliente.naCamadaDaEquipe(() -> {
			dentro.set(ContextoDoCliente.entrarNoCliente(B, () -> chaves() + " cliente=" + ContextoDoCliente.exigir()));
			depois.set(chaves());
			assertThat(ContextoDoCliente.atual()).isEmpty();
			return null;
		});
		assertThat(dentro.get()).isEqualTo("2| cliente=2");
		assertThat(depois.get()).isEqualTo("|equipe");
	}

	@Test
	void caf4_3_naCamadaDaEquipe_dentro_de_sessao_de_cliente_ou_de_acesso_e_erro() {
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> ContextoDoCliente.naCamadaDaEquipe(() -> 1))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.global(() -> ContextoDoCliente.naCamadaDaEquipe(() -> 1)))
				.as("o global declarado também é um contexto ligado sem equipe").isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.daEquipe(COM_ACESSO, A, () -> ContextoDoCliente.naCamadaDaEquipe(() -> 1)))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void caf4_3_o_membro_na_instalacao_dele_abre_a_camada_e_a_sessao_dele_continua_la_dentro() {
		var visto = new AtomicReference<String>();
		ContextoDoCliente.daEquipe(MEMBRO, A, () -> {
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				visto.set(chaves() + " " + ContextoDoCliente.equipe().orElseThrow().login());
				return null;
			});
			assertThat(ContextoDoCliente.atual()).contains(A);
			assertThat(chaves()).isEqualTo("1|");
			return null;
		});
		assertThat(visto.get()).isEqualTo("|equipe ana");
	}

	@Test
	void caf4_3_o_filtro_de_uma_rota_sem_sessao_troca_o_cliente_do_token_pela_camada() {
		// um Authorization de usuário que o login nem usa: o filtro ligou o cliente do token (doPedido); a camada o substitui
		var visto = new AtomicReference<String>();
		ContextoDoCliente.doPedido(B, () -> ContextoDoCliente.naCamadaDaEquipe(() -> {
			visto.set(chaves());
			return null;
		}));
		assertThat(visto.get()).isEqualTo("|equipe");
	}

	@Test
	void caf4_3_entrarNoCliente_fora_da_camada_e_erro() {
		assertThatThrownBy(() -> ContextoDoCliente.entrarNoCliente(A, () -> 1)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> ContextoDoCliente.entrarNoCliente(B, () -> 1))).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> ContextoDoCliente.daEquipe(MEMBRO, A, () -> ContextoDoCliente.entrarNoCliente(B, () -> 1)))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void caf4_3_executar_outro_cliente_de_dentro_da_camada_continua_proibido_so_o_caminho_explicito_entra() {
		assertThatThrownBy(() -> ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.executar(A, () -> 1))).isInstanceOf(IllegalStateException.class);
		// dentro do cliente acessado, outro cliente também não
		assertThatThrownBy(() -> ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(A, () -> ContextoDoCliente.executar(B, () -> 1))))
				.isInstanceOf(IllegalStateException.class);
		// o mesmo cliente é transparente
		assertThat(ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(A, () -> ContextoDoCliente.executar(A, () -> 5)))).isEqualTo(5);
	}

	@Test
	void caf4_3_com_transacao_aberta_as_duas_formas_lancam() {
		TransactionSynchronizationManager.initSynchronization();
		TransactionSynchronizationManager.setActualTransactionActive(true);
		try {
			assertThatThrownBy(() -> ContextoDoCliente.naCamadaDaEquipe(() -> 1)).isInstanceOf(IllegalStateException.class).hasMessageContaining("transação");
			assertThatThrownBy(() -> ContextoDoCliente.daEquipe(MEMBRO, A, () -> ContextoDoCliente.naCamadaDaEquipe(() -> 1)))
					.isInstanceOf(IllegalStateException.class);
		}
		finally {
			TransactionSynchronizationManager.setActualTransactionActive(false);
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	void caf4_3_com_transacao_aberta_dentro_da_camada_entrarNoCliente_lanca() {
		var camada = ContextoDoCliente.naCamadaDaEquipe(() -> {
			TransactionSynchronizationManager.initSynchronization();
			TransactionSynchronizationManager.setActualTransactionActive(true);
			try {
				assertThatThrownBy(() -> ContextoDoCliente.entrarNoCliente(A, () -> 1)).isInstanceOf(IllegalStateException.class)
						.hasMessageContaining("transação");
			}
			finally {
				TransactionSynchronizationManager.setActualTransactionActive(false);
				TransactionSynchronizationManager.clearSynchronization();
			}
			return "ok";
		});
		assertThat(camada).isEqualTo("ok");
	}

	@Test
	void caf4_3_thread_virtual_com_propagar_leva_a_sessao_da_equipe_e_as_chaves() throws Exception {
		var visto = new AtomicReference<String>();
		ContextoDoCliente.daEquipe(MEMBRO, A, () -> {
			Thread t = Thread.ofVirtual()
					.unstarted(ContextoDoCliente.propagar(() -> visto.set(ContextoDoCliente.equipe().orElseThrow().login() + " " + chaves())));
			t.start();
			t.join();
			return null;
		});
		assertThat(visto.get()).isEqualTo("ana 1|");
		// sem propagar, a thread virtual não tem contexto nenhum: falha fechada na conexão
		var semContexto = new AtomicReference<Throwable>();
		ContextoDoCliente.daEquipe(MEMBRO, A, () -> {
			Thread t = Thread.ofVirtual().unstarted(() -> {
				try {
					chaves();
				}
				catch (Throwable erro) {
					semContexto.set(erro);
				}
			});
			t.start();
			t.join();
			return null;
		});
		assertThat(semContexto.get()).isInstanceOf(SemClienteNoContexto.class);
	}

	@Test
	void a_sessao_da_equipe_so_existe_dentro_de_um_contexto_da_equipe() {
		assertThat(ContextoDoCliente.equipe()).isEmpty();
		ContextoDoCliente.executar(A, () -> assertThat(ContextoDoCliente.equipe()).isEmpty());
		ContextoDoCliente.daEquipe(MEMBRO, A, () -> assertThat(ContextoDoCliente.equipe()).contains(MEMBRO));
	}
}
