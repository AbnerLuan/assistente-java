package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * A conexão do pool carrega o cliente do contexto (spec F2a, D2, CAF2.6 e CAF2.7): pool de UMA conexão real, sequência A, global, B, devolução com
 * falha, cliente que não chega a ser posto. O que a retirada anterior deixou na conexão nunca chega à seguinte.
 */
class ClienteNaConexaoTest {

	private static final ZoneId UTC = ZoneId.of("UTC");

	private static final IdDoCliente A = new IdDoCliente(1);
	private static final IdDoCliente B = new IdDoCliente(2);

	private Banco banco;
	private HikariDataSource pool;
	private DataSource fonte;

	@BeforeEach
	void montar() {
		banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(1, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('a', 'da-a', now())");
		banco.semearComoDono(2, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('b', 'da-b', now())");
		pool = banco.poolSemClienteDaApp(UTC);
		fonte = ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, UTC));
	}

	@AfterEach
	void fechar() {
		pool.close();
	}

	private long numeros() {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM numero")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private String valorNaConexao(Connection c) throws SQLException {
		try (Statement s = c.createStatement(); var rs = s.executeQuery("SELECT current_setting('app.tenant_id', true)")) {
			rs.next();
			return rs.getString(1);
		}
	}

	@Test
	void caf2_7_a_sequencia_a_global_b_nunca_deixa_o_cliente_anterior_na_conexao() throws Exception {
		assertThat(pool.getMaximumPoolSize()).isEqualTo(1);
		assertThat(ContextoDoCliente.executar(A, () -> numeros())).isEqualTo(1);
		// a conexão voltou ao pool zerada (o que a próxima retirada sobrescreve de qualquer jeito)
		try (Connection crua = pool.getConnection()) {
			assertThat(valorNaConexao(crua)).isEmpty();
		}
		// global: nenhuma linha de negócio, mesmo a conexão tendo servido A um instante antes
		assertThat(ContextoDoCliente.global(() -> numeros())).isZero();
		assertThat(ContextoDoCliente.executar(B, () -> numeros())).isEqualTo(1);
		assertThat(ContextoDoCliente.executar(B, () -> {
			try (Connection c = fonte.getConnection()) {
				return valorNaConexao(c);
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		})).isEqualTo("2");
	}

	@Test
	void caf2_7_o_global_poe_valor_vazio_e_nao_o_do_cliente_anterior() throws Exception {
		ContextoDoCliente.executar(A, () -> numeros());
		String valor = ContextoDoCliente.global(() -> {
			try (Connection c = fonte.getConnection()) {
				return valorNaConexao(c);
			}
		});
		assertThat(valor).isEmpty();
	}

	@Test
	void caf2_7_devolucao_com_falha_no_set_config_a_retirada_seguinte_sobrescreve() throws Exception {
		// A conexão devolvida dentro de uma transação abortada: o set_config da devolução falha (ele é engolido) e o cliente A pode ficar nela
		ContextoDoCliente.executar(A, () -> {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
				c.setAutoCommit(false);
				assertThatThrownBy(() -> s.execute("SELECT 1/0")).isInstanceOf(SQLException.class);
				// c.close() (do try) agora: a transação está abortada
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
		// a retirada seguinte, de B, só enxerga B (e de global, ninguém)
		assertThat(ContextoDoCliente.executar(B, () -> numeros())).isEqualTo(1);
		assertThat(ContextoDoCliente.global(() -> numeros())).isZero();
	}

	@Test
	void caf2_6_sem_cliente_nenhuma_consulta_chega_ao_banco() {
		var retiradas = new AtomicInteger();
		var contando = ClienteNaConexao.envolver(new DelegatingDataSource(pool) {
			@Override
			public Connection getConnection() throws SQLException {
				retiradas.incrementAndGet();
				return super.getConnection();
			}
		});
		assertThatThrownBy(contando::getConnection).isInstanceOf(SemClienteNoContexto.class);
		assertThat(retiradas).hasValue(0);
		assertThat(ContextoDoCliente.executar(A, () -> {
			try (Connection c = contando.getConnection()) {
				return retiradas.get();
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		})).isEqualTo(1);
	}

	@Test
	void conexao_que_nao_aceita_o_set_config_nao_e_entregue_e_e_fechada() {
		var fechadas = new AtomicInteger();
		DataSource quebrada = new DelegatingDataSource(pool) {
			@Override
			public Connection getConnection() throws SQLException {
				Connection real = super.getConnection();
				return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, metodo, args) -> {
					if (metodo.getName().equals("prepareStatement")) {
						throw new SQLException("sem set_config");
					}
					if (metodo.getName().equals("close")) {
						fechadas.incrementAndGet();
					}
					try {
						return metodo.invoke(real, args);
					}
					catch (java.lang.reflect.InvocationTargetException erro) {
						throw erro.getCause();
					}
				});
			}
		};
		var envolvida = ClienteNaConexao.envolver(quebrada);
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> envolvida.getConnection())).isInstanceOf(SQLException.class).hasMessage("sem set_config");
		assertThat(fechadas).hasValue(1);
	}

	@Test
	void fixar_no_pool_poe_o_cliente_em_cada_conexao_fisica_de_um_pool_sem_contexto() throws Exception {
		var proprio = banco.poolSemClienteDaApp(UTC);
		try {
			ClienteNaConexao.fixarNoPool(proprio, B);
			try (Connection c = proprio.getConnection()) {
				assertThat(valorNaConexao(c)).isEqualTo("2");
			}
		}
		finally {
			proprio.close();
		}
	}

	@Test
	void a_borda_continua_devolvendo_os_tipos_de_hoje_por_dentro_do_cliente() throws Exception {
		// a ordem é Hikari -> AdaptadorDaBorda -> ClienteNaConexao: uma data sai como o texto do contrato
		banco.semearComoDono(1, "INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'resposta', 1, '2026-11-25T10:00:00+00:00')");
		String texto = ContextoDoCliente.executar(A, () -> {
			try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery("SELECT criado_em FROM uso")) {
				rs.next();
				return rs.getString(1);
			}
			catch (SQLException erro) {
				throw new IllegalStateException(erro);
			}
		});
		assertThat(texto).isEqualTo("2026-11-25T10:00:00");
	}
}
