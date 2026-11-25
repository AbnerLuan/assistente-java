package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA13.4 e CA13.5 com a empresa FORA DO AR: a URL do síncrono aponta para uma porta fechada do loopback. O ConnectError espera 5 s
 * (a {@link EsperaDaNovaTentativaDeTeste} registra sem dormir) e tenta UMA vez de novo com o mesmo pedido_id; o prazo total
 * de 300 s (4 s no teste) inclui a espera.
 */
@Timeout(120)
class EndpointPortaFechadaTest extends BaseDaEmpresa {

	static final int PORTA = ServidorFalso.portaFechada();

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, "http://127.0.0.1:" + PORTA + "/base");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_6_falhas_viram_erro_sem_excecao_e_sem_nova_tentativa (conexão recusada), test_qa_spec05_endpoint.py::test_qa_connect_error_repete_uma_vez
	@Test
	void ca13_4_porta_fechada_espera_5_s_tenta_uma_vez_de_novo_e_da_conexao() {
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("conexao");
		assertThat(r.httpStatus()).isNull();
		assertThat(r.acao()).isNull();
		assertThat(esperaDaNovaTentativa.pedidas()).containsExactly(Duration.ofSeconds(5));
	}

	// port: test_qa_spec05_endpoint.py::test_qa_connect_error_depois_aceita
	@Test
	void ca13_4_recusa_e_depois_aceita_da_sucesso_na_segunda_com_o_mesmo_pedido_id() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		var viva = new AtomicReference<ServidorFalso>();
		esperaDaNovaTentativa.aoEsperar = () -> {
			var s = new ServidorFalso(false, null, PORTA);
			s.acao(t -> t.responder(200, EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(t.pedido), "responder", Map.of())));
			viva.set(s);
		};
		try {
			var r = chamar(pedido);
			assertThat(r.erro()).isNull();
			assertThat(r.acao()).isEqualTo("responder");
			assertThat(esperaDaNovaTentativa.pedidas()).hasSize(1);
			var vistos = viva.get().pedidos();
			assertThat(vistos).hasSize(1);
			assertThat(vistos.getFirst().header("idempotency-key")).as("o mesmo pedido_id na nova tentativa").isEqualTo(pedido.get("pedido_id"));
		}
		finally {
			if (viva.get() != null) {
				viva.get().close();
			}
		}
	}

	// port: test_qa_spec05_volta1.py::test_qa_v1_prazo_estoura_durante_a_espera_da_nova_tentativa
	@Test
	void ca13_5_o_prazo_que_estoura_durante_a_espera_da_nova_tentativa_da_timeout() {
		esperaDaNovaTentativa.dormirDeVerdade = true;
		long inicio = System.nanoTime();
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
		assertThat(r.erro()).isEqualTo("timeout");
		assertThat(ms).as("o prazo total de 4 s corta a espera de 5 s").isBetween(3500L, 4900L);
	}

	// port: test_qa_spec05_volta1.py::test_qa_v1_cancelamento_aborta_a_espera
	@Test
	void ca13_5_o_cancelamento_durante_a_espera_da_nova_tentativa_propaga_e_aborta_a_espera() throws Exception {
		esperaDaNovaTentativa.dormirDeVerdade = true;
		var erro = new AtomicReference<Throwable>();
		var thread = Thread.ofVirtual().unstarted(Propaga.run(() -> {
			try {
				chamar(PedidosDaEmpresa.pedidoV1());
			}
			catch (Throwable t) {
				erro.set(t);
			}
		}));
		thread.start();
		esperarAte(() -> !esperaDaNovaTentativa.pedidas().isEmpty(), 15);
		thread.interrupt();
		thread.join(Duration.ofSeconds(3));
		assertThat(thread.isAlive()).isFalse();
		assertThat(erro.get()).isInstanceOf(java.util.concurrent.CancellationException.class);
	}

	// port: test_spec05_endpoint_sombra.py::test_excecao_inesperada_conclui_com_erro_interno (o log da falha de conexão não leva a URL)
	@Test
	void ca13_7_o_log_do_pedido_com_conexao_recusada_nao_leva_a_url_so_o_host() {
		chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(log.tudo()).contains("Endpoint da empresa (127.0.0.1): pedido ").contains("conexao").doesNotContain("/base").doesNotContain(":" + PORTA);
	}
}
