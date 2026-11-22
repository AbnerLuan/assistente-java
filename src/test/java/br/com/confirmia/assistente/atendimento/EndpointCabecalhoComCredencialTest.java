package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** D6: com {@code X-Api-Key} e credencial na URL, os dois cabeçalhos saem (só o {@code Authorization} é substituído pelo Basic). */
@Timeout(120)
class EndpointCabecalhoComCredencialTest extends BaseDaEmpresa {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, "http://usuario:senha@127.0.0.1:" + EmpresaFalsa.compartilhada().porta() + "/base",
				"ATENDIMENTO_LLM_AUTH_CABECALHO=X-Api-Key", "ATENDIMENTO_LLM_AUTH_VALOR=chave-sintetica-0002");
	}

	@Test
	void ca13_3_x_api_key_e_o_basic_da_url_saem_juntos() {
		chamar(PedidosDaEmpresa.pedidoV1());
		var p = falsa.pedidos().getFirst();
		assertThat(p.header("x-api-key")).isEqualTo("chave-sintetica-0002");
		assertThat(p.header("authorization")).isEqualTo("Basic " + Base64.getEncoder().encodeToString("usuario:senha".getBytes(StandardCharsets.UTF_8)));
	}
}
