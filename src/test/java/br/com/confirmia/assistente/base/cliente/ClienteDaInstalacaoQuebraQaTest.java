package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import br.com.confirmia.assistente.base.banco.AdaptadorDaBorda;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F2a: o cliente da instalação com configuração hostil, o filtro que liga o cliente em todo pedido (nada que venha do pedido o escolhe, D10),
 * e a conferência de subida do cliente da instalação.
 */
class ClienteDaInstalacaoQuebraQaTest {

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "abc", "1.5", "1;2", "99999999999999999999", "", "   ", "0x2", "1e2", "NULL"})
	void qa_configuracao_invalida_recusa_a_subida_com_a_chave_no_texto(String valor) {
		var ambiente = new MockEnvironment().withProperty(ClienteDaInstalacao.CHAVE, valor);
		assertThatThrownBy(() -> new ClienteDaInstalacao(ambiente)).isInstanceOf(IllegalStateException.class).hasMessageContaining(ClienteDaInstalacao.CHAVE);
	}

	@Test
	void qa_digito_unicode_na_configuracao_vale_o_numero_e_a_conexao_sempre_recebe_ascii() {
		// Long.parseLong aceita dígitos Unicode ("٢" = 2): inofensivo (a configuração é do operador), mas o que vai ao banco é sempre Long.toString
		var id = new ClienteDaInstalacao(new MockEnvironment().withProperty(ClienteDaInstalacao.CHAVE, "٢")).id();
		assertThat(id.valor()).isEqualTo(2);
		assertThat(id.toString()).isEqualTo("2");
	}

	@Test
	void qa_sem_configuracao_e_o_cliente_1_e_com_espacos_em_volta_vale_o_numero() {
		assertThat(new ClienteDaInstalacao(new MockEnvironment()).id().valor()).isEqualTo(1);
		assertThat(new ClienteDaInstalacao(new MockEnvironment().withProperty(ClienteDaInstalacao.CHAVE, " 7 ")).id().valor()).isEqualTo(7);
	}

	@Test
	void qa_o_filtro_liga_sempre_o_cliente_da_instalacao_e_ignora_cabecalho_parametro_e_corpo() throws Exception {
		var filtro = new FiltroDoCliente(new ClienteDaInstalacao(new MockEnvironment().withProperty(ClienteDaInstalacao.CHAVE, "1")));
		var visto = new AtomicReference<Long>();
		var pedido = new MockHttpServletRequest("POST", "/api/qualquer");
		pedido.addHeader("X-Tenant-Id", "2");
		pedido.addHeader("X-Cliente", "2");
		pedido.addHeader("Tenant", "2");
		pedido.addHeader("Authorization", "Bearer 2");
		pedido.setParameter("tenant_id", "2");
		pedido.setParameter("cliente_id", "2");
		pedido.setContent("{\"tenant_id\": 2, \"cliente\": 2}".getBytes());
		filtro.doFilter(pedido, new MockHttpServletResponse(), new MockFilterChain() {
			@Override
			public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
				visto.set(ContextoDoCliente.exigir().valor());
			}
		});
		assertThat(visto.get()).isEqualTo(1L);
	}

	@Test
	void qa_filtro_com_excecao_na_cadeia_nao_deixa_o_cliente_ligado_na_thread() throws Exception {
		var filtro = new FiltroDoCliente(new ClienteDaInstalacao(new MockEnvironment()));
		assertThatThrownBy(() -> filtro.doFilter(new MockHttpServletRequest("GET", "/x"), new MockHttpServletResponse(), new MockFilterChain() {
			@Override
			public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
				throw new IllegalStateException("falha da rota");
			}
		})).isInstanceOf(IllegalStateException.class).hasMessage("falha da rota");
		assertThat(ContextoDoCliente.atual()).isEmpty();
		// a exceção verificada também atravessa o filtro sem virar outra coisa
		assertThatThrownBy(() -> filtro.doFilter(new MockHttpServletRequest("GET", "/x"), new MockHttpServletResponse(), new MockFilterChain() {
			@Override
			public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) throws java.io.IOException {
				throw new java.io.IOException("cliente fechou a conexão");
			}
		})).isInstanceOf(java.io.IOException.class);
		assertThat(ContextoDoCliente.atual()).isEmpty();
	}

	@Test
	void qa_dois_pedidos_seguidos_na_mesma_thread_nao_herdam_nada_um_do_outro() throws Exception {
		var filtro = new FiltroDoCliente(new ClienteDaInstalacao(new MockEnvironment()));
		for (int i = 0; i < 3; i++) {
			filtro.doFilter(new MockHttpServletRequest("GET", "/x"), new MockHttpServletResponse(), new MockFilterChain());
			assertThat(ContextoDoCliente.atual()).isEmpty();
		}
	}

	@Test
	void qa_cliente_da_instalacao_inexistente_suspenso_ou_encerrado_recusa_a_subida() throws Exception {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'Suspenso', 'suspenso')");
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome, situacao) VALUES (3, 'Encerrado', 'encerrado')");
		var pool = banco.poolSemClienteDaApp(ZoneId.of("UTC"));
		try {
			var jdbc = JdbcClient.create(ClienteNaConexao.envolver(AdaptadorDaBorda.envolver(pool, ZoneId.of("UTC"))));
			for (String[] caso : new String[][]{{"1", null}, {"2", "suspenso"}, {"3", "encerrado"}, {"9", "não existe"}}) {
				var conferencia = new ConferenciaDoClienteDaInstalacao(jdbc,
						new ClienteDaInstalacao(new MockEnvironment().withProperty(ClienteDaInstalacao.CHAVE, caso[0])));
				if (caso[1] == null) {
					conferencia.conferir();
				}
				else {
					assertThatThrownBy(conferencia::conferir).isInstanceOf(IllegalStateException.class).hasMessageContaining(caso[1]);
				}
			}
		}
		finally {
			pool.close();
		}
	}
}
