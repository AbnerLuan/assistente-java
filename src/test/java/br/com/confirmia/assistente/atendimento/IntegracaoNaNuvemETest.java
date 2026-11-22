package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** CA13.26: com ATENDIMENTO_PROVEDOR=nuvem a situação não mostra endpoint nenhum e o testar dá 409 sem nenhum pedido. */
@Timeout(120)
class IntegracaoNaNuvemETest extends BaseDaNuvem {

	private String get(String token) {
		return texto(chamar(pedido(BaseDaIntegracao.ROTA, token)));
	}

	private org.springframework.test.web.servlet.MvcResult testar(String token) {
		return chamar(MockMvcRequestBuilders.post(BaseDaIntegracao.ROTA_TESTAR).header("Authorization", "Bearer " + token));
	}

	// port: test_spec17_integracao.py::test_ca17_6_nuvem_situacao_sem_url_cabecalho_credencial_nem_erros
	@Test
	void ca13_26_a_situacao_na_nuvem_na_ordem_do_python() {
		assertThat(get(tokenDoDono())).isEqualTo("{\"provedor\":\"nuvem\",\"configurado\":true,\"timeout_s\":300,\"concorrencia\":10,"
				+ "\"versao_contrato\":1,\"url\":null,\"cabecalho_auth\":null,\"auth_definida\":null,\"erros\":[]}");
	}

	// port: test_spec17_integracao.py::test_ca17_6_nuvem_post_409_sem_chamar_nada / test_ca17_6_nuvem_usuario_so_de_ver_recebe_403_antes_do_409
	@Test
	void ca13_26_o_testar_na_nuvem_da_409_sem_pedido_e_o_usuario_de_ver_recebe_403_antes_do_409() {
		var r = testar(tokenDoDono());
		assertThat(status(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("Esta instalação não usa o endpoint da empresa");
		assertThat(contar("atendimento_pedido", "")).isZero();
		String ver = tokenDoUsuario(criarUsuario("so-ver", Map.of("atendimento_integracao", "ver")));
		assertThat(status(testar(ver))).isEqualTo(403);
		assertThat(status(testar(null == ver ? "" : "lixo"))).isEqualTo(401);
	}
}
