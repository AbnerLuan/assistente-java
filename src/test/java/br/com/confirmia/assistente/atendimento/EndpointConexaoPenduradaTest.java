package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.4: a conexão que não abre no prazo de conexão vira {@code conexao}, SEM nova tentativa (ConnectTimeout não repete). Um socket do
 * loopback com a fila de espera cheia e que nunca aceita deixa o próximo connect pendurado. Se o sistema operacional recusar em vez de
 * pendurar, o teste se pula com o motivo (não há como provar o prazo de conexão sem isso, sem sair do loopback).
 */
@Timeout(120)
class EndpointConexaoPenduradaTest extends BaseDaEmpresa {

	private static final ServerSocket CHEIO;
	private static final List<Socket> OCUPANDO = new ArrayList<>();

	static {
		try {
			CHEIO = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
			for (int i = 0; i < 4; i++) {
				var s = new Socket();
				try {
					s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), CHEIO.getLocalPort()), 300);
				}
				catch (java.io.IOException cheio) {
					// a fila encheu
				}
				OCUPANDO.add(s);
			}
		}
		catch (java.io.IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, "http://127.0.0.1:" + CHEIO.getLocalPort() + "/base");
	}

	@AfterAll
	static void fechar() throws Exception {
		for (var s : OCUPANDO) {
			s.close();
		}
		CHEIO.close();
	}

	// port: test_qa_spec05_endpoint.py::test_qa_connect_timeout_vira_conexao_sem_nova_tentativa
	@Test
	void ca13_4_conexao_que_nao_abre_no_prazo_da_conexao_sem_nova_tentativa() {
		boolean pendura;
		try (var sonda = new Socket()) {
			sonda.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), CHEIO.getLocalPort()), 400);
			pendura = false;
		}
		catch (java.net.SocketTimeoutException p) {
			pendura = true;
		}
		catch (java.io.IOException recusada) {
			pendura = false;
		}
		assumeTrue(pendura, "este sistema recusa em vez de pendurar o connect com a fila cheia: o prazo de conexão não é provável aqui");
		long inicio = System.nanoTime();
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();
		assertThat(r.erro()).isEqualTo("conexao");
		assertThat(esperaDaNovaTentativa.pedidas()).as("ConnectTimeout não repete").isEmpty();
		assertThat(ms).as("o prazo de conexão de teste é 1 s").isBetween(900L, 3500L);
	}
}
