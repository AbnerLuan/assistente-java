package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** CA13.4: o certificado que o cliente não confia conta como recusa (ConnectError): espera 5 s, tenta de novo e dá {@code conexao}. */
@Timeout(120)
class EndpointCertificadoInvalidoTest extends BaseDaEmpresa {

	private static final ServidorFalso NAO_CONFIADO = new ServidorFalso(true, TlsDeTeste.NAO_CONFIADO);

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, NAO_CONFIADO.url() + "/base");
	}

	@AfterAll
	static void fechar() {
		NAO_CONFIADO.close();
	}

	// port: test_qa_spec05_endpoint.py::test_qa_certificado_invalido_vira_conexao
	@Test
	void ca13_4_certificado_invalido_conta_como_recusa_com_uma_nova_tentativa_e_conexao() {
		NAO_CONFIADO.acao(t -> t.responder(200, "{}"));
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.erro()).isEqualTo("conexao");
		assertThat(r.httpStatus()).isNull();
		assertThat(esperaDaNovaTentativa.pedidas()).containsExactly(Duration.ofSeconds(5));
		assertThat(NAO_CONFIADO.pedidos()).as("o handshake falha antes de qualquer pedido HTTP").isEmpty();
	}
}
