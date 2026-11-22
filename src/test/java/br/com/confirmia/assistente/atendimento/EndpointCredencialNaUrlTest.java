package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * D6 e CA13.3: credencial embutida na URL do síncrono ({@code http://usuario:senha@host/base/}). O alvo do pedido não leva
 * {@code usuario:senha}; o {@code Authorization} é o Basic {@code base64(unquote(usuario):unquote(senha))} em UTF-8 e SUBSTITUI o
 * cabeçalho de ATENDIMENTO_LLM_AUTH_CABECALHO quando os dois se chamam Authorization (httpx/_client.py:469-471, _auth.py:136). Aqui o
 * AUTH_VALOR existe e o cabeçalho é o padrão (Authorization).
 */
@Timeout(120)
class EndpointCredencialNaUrlTest extends BaseDaEmpresa {

	static final String SENHA_LITERAL = "s%40nh%C3%A1%2F%3F%23";
	static final String USUARIO_LITERAL = "us%C3%A9r";
	static final String AUTH_VALOR = "TOK-SINTETICO-DO-AUTH-VALOR-77";

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		var f = EmpresaFalsa.compartilhada();
		sincronoCom(registro, "http://" + USUARIO_LITERAL + ":" + SENHA_LITERAL + "@127.0.0.1:" + f.porta() + "/base/",
				"ATENDIMENTO_LLM_AUTH_VALOR=" + AUTH_VALOR);
	}

	// port: test_spec17_integracao.py::test_chamar_com_arroba_na_credencial (o chamar com a credencial embutida)
	@Test
	void ca13_3_o_alvo_nao_traz_usuario_e_senha_e_o_authorization_e_o_basic_decodificado() {
		var pedido = PedidosDaEmpresa.pedidoV1();
		var r = chamar(pedido);
		assertThat(r.erro()).isNull();
		var p = falsa.pedidos().getFirst();
		assertThat(p.alvo()).isEqualTo("/base/v1/responder");
		String esperado = "Basic " + Base64.getEncoder().encodeToString("usér:s@nhá/?#".getBytes(StandardCharsets.UTF_8));
		assertThat(p.cabecalhos().get("authorization")).as("um Authorization só: o Basic substitui o do AUTH_VALOR").containsExactly(esperado);
		assertThat(p.cabecalhos().values().stream().flatMap(java.util.List::stream).toList()).doesNotContain(AUTH_VALOR);
		assertThat(p.header("idempotency-key")).isEqualTo(pedido.get("pedido_id"));
	}

	@Test
	void ca13_3_o_log_nao_leva_a_credencial_literal_decodificada_nem_o_basic() {
		chamar(PedidosDaEmpresa.pedidoV1());
		String basic = Base64.getEncoder().encodeToString("usér:s@nhá/?#".getBytes(StandardCharsets.UTF_8));
		assertThat(log.tudo()).doesNotContain(SENHA_LITERAL).doesNotContain("s@nhá").doesNotContain(USUARIO_LITERAL).doesNotContain(basic)
			.doesNotContain(AUTH_VALOR).contains("Endpoint da empresa (127.0.0.1)");
	}

	@Test
	void ca13_21_o_cliente_conhece_os_segredos_da_url_e_do_auth_valor() {
		assertThat(clienteEndpoint.segredos()).contains(AUTH_VALOR, "usér", "s@nhá/?#", "usér:s@nhá/?#", USUARIO_LITERAL + ":" + SENHA_LITERAL,
				Base64.getEncoder().encodeToString("usér:s@nhá/?#".getBytes(StandardCharsets.UTF_8)));
		assertThat(clienteEndpoint.semSegredo("eco " + AUTH_VALOR + " fim")).isEqualTo("eco [credencial] fim");
	}

	// port: test_spec17_integracao.py::test_url_publica_*, test_ca17_* (a URL pública é da 13b; aqui só o host)
	@Test
	void ca13_3_o_host_nunca_leva_a_credencial() {
		assertThat(clienteEndpoint.host()).isEqualTo("127.0.0.1");
		assertThat(clienteEndpoint.toString()).doesNotContain("s@nhá").doesNotContain(SENHA_LITERAL).doesNotContain(AUTH_VALOR);
		assertThat(configDaEmpresa.toString()).doesNotContain(SENHA_LITERAL).doesNotContain(AUTH_VALOR);
	}

	@SuppressWarnings("unused")
	private static final Map<String, String> NADA = Map.of();
}
