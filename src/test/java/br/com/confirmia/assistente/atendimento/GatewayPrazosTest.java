package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.14: os prazos do gateway (gateway.py:810-853, contrato seção 6): 300 s para tudo (4 s no teste), {@code sem_retorno}, o login que
 * estoura é {@code auth_timeout}, o envio que estoura é {@code timeout}, e a espera do retorno não segura conexão nem lock.
 */
@Timeout(180)
class GatewayPrazosTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	// port: test_spec28_gateway.py::test_ca28_13_14_sem_retorno_no_prazo_e_retorno_atrasado_ignorado, test_qa_spec28_ataques.py::test_volta1_sem_retorno_cancela_o_future
	@Test
	void ca13_14_sem_retorno_no_prazo_total_da_sem_retorno_cancela_o_futuro_e_nada_fica_registrado() {
		long inicio = System.nanoTime();
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
		assertThat(r.erro()).isEqualTo("sem_retorno");
		assertThat(r.gatewayStatus()).isEqualTo("ENVIADA_IA");
		assertThat(r.transporte()).isEqualTo("gateway");
		assertThat(ms).isBetween(3500L, 9000L);
		assertThat(esperas.registradas()).isZero();
	}

	// port: test_spec28_gateway.py::test_ca28_13_timeout_do_integracao
	@Test
	void ca13_14_o_integracao_que_nao_responde_no_prazo_da_integracao_da_timeout() {
		gwFalso.proxima((t, e) -> t.calar(10));
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("timeout");
		assertThat(r.httpStatus()).isNull();
	}

	@Test
	void ca13_14_o_prazo_total_que_estoura_no_login_da_auth_timeout() {
		gwFalso.atrasoAuthMs = 800;
		var r = clienteGateway.chamar(PedidosDaEmpresa.pedidoV1(), 77L, Duration.ofMillis(300));
		assertThat(r.erro()).isEqualTo("auth_timeout");
	}

	// port: test_qa_spec28_ataques.py::test_corrida_callback_e_prazo_nunca_dobra_nem_contradiz (o recibo lento que passa do prazo total)
	@Test
	void ca13_14_o_prazo_total_que_estoura_no_envio_da_timeout_e_o_recibo_lento_nao_espera_o_retorno() {
		gwFalso.proxima((t, e) -> {
			Thread.sleep(700);
			t.responder(200, gwFalso.recibo(e));
		});
		long inicio = System.nanoTime();
		var r = clienteGateway.chamar(PedidosDaEmpresa.pedidoV1(), 77L, Duration.ofMillis(300));
		assertThat(r.erro()).isEqualTo("timeout");
		assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofMillis(1500));
		assertThat(r.gatewayStatus()).as("o recibo nem foi lido").isNull();
		assertThat(esperas.registradas()).isZero();
	}

	// port: test_spec28_gateway.py::test_ca28_5_10_responder_pelo_callback_sem_lock_nem_conexao_na_espera
	@Test
	void ca13_14_durante_a_espera_do_retorno_nenhuma_conexao_fica_aberta() throws Exception {
		var pedido = PedidosDaEmpresa.pedidoV1();
		String id = (String) pedido.get("pedido_id");
		var f = chamarEmSegundoPlano(pedido, 77L);
		esperarRecibo(id);
		// o contador do servidor falso cai um instante depois de o cliente ler o recibo (corrida do teste, pendencias 13a item 9)
		esperarAte(() -> gwFalso.emCurso() == 0, 5);
		assertThat(gwFalso.emCurso()).as("a espera é só o futuro").isZero();
		enviarRetorno(id, Map.of());
		assertThat(esperarResultado(f).acao()).isEqualTo("responder");
	}

	@Test
	void ca13_14_depois_de_cada_pedido_nenhuma_conexao_fica_em_curso_e_o_token_e_reaproveitado() {
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		chamar(PedidosDaEmpresa.pedidoV1());
		chamar(PedidosDaEmpresa.pedidoV1());
		// um login (token em cache), dois envios: duas conexões ao /integracao (uma por pedido), nenhuma retida
		assertThat(gwFalso.logins.get()).isEqualTo(1);
		assertThat(gwFalso.integracoes()).hasSize(2);
		// o contador do servidor falso cai quando o tratador dele termina, um instante depois de o cliente ler a resposta
		esperarAte(() -> gwFalso.emCurso() == 0, 5);
		assertThat(gwFalso.emCurso()).isZero();
	}
}
