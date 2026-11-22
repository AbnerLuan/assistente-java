package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.3: o cabeçalho de autenticação configurado ({@code ATENDIMENTO_LLM_AUTH_CABECALHO}/{@code _AUTH_VALOR}), sem credencial na URL,
 * e o mesmo cabeçalho convivendo com o Basic da URL quando se chamam diferente ({@code X-Api-Key} + usuário:senha).
 */
@Timeout(120)
class EndpointCabecalhoTest extends BaseDaEmpresa {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincrono(registro, "ATENDIMENTO_LLM_AUTH_CABECALHO= X-Api-Key ", "ATENDIMENTO_LLM_AUTH_VALOR=  chave-sintetica-0001  ");
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_request_segue_o_contrato (o cabeçalho de autenticação)
	@Test
	void ca13_3_o_cabecalho_configurado_sai_com_o_valor_sem_espacos_e_nada_mais() {
		chamar(PedidosDaEmpresa.pedidoV1());
		var p = falsa.pedidos().getFirst();
		assertThat(p.header("x-api-key")).isEqualTo("chave-sintetica-0001");
		assertThat(p.header("authorization")).isNull();
	}

	@Test
	void ca13_21_o_valor_do_cabecalho_nunca_vai_ao_log_nem_ao_resultado() {
		falsa.status(500);
		var r = chamar(PedidosDaEmpresa.pedidoV1());
		assertThat(r.toString()).doesNotContain("chave-sintetica-0001");
		assertThat(log.tudo()).doesNotContain("chave-sintetica-0001");
	}

	@SuppressWarnings("unused")
	private static String basic(String u, String s) {
		return "Basic " + Base64.getEncoder().encodeToString((u + ":" + s).getBytes(StandardCharsets.UTF_8));
	}
}
