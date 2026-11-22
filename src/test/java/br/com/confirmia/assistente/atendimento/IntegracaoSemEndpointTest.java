package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** QA da 13b: o síncrono sem ATENDIMENTO_LLM_URL (empresa ainda não configurada): situação sem URL, testar 409 sem chamar nada. */
@Timeout(120)
class IntegracaoSemEndpointTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, "");
	}

	// port: test_spec17_integracao.py::test_ca17_2_sem_endpoint_configurado
	@Test
	void ca13_27_sem_endpoint_a_situacao_diz_configurado_false_sem_url_nem_erros() {
		var s = corpo(lerSituacao(tokenDoDono()));
		assertThat(s.get("provedor").asString()).isEqualTo("empresa");
		assertThat(s.get("configurado").asBoolean()).isFalse();
		assertThat(s.get("url").isNull()).isTrue();
		assertThat(s.get("auth_definida").asBoolean()).isFalse();
		assertThat(s.get("erros").size()).isZero();
	}

	// port: test_spec17_integracao.py::test_ca17_4_sem_endpoint_configurado_409_sem_chamar / test_ca17_5_409_do_sem_endpoint_nao_consome_o_intervalo
	@Test
	void ca13_29_sem_endpoint_o_testar_da_409_sem_chamar_e_o_409_nao_consome_o_intervalo() {
		var r = testar(tokenDoDono());
		assertThat(status(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).contains("não está configurado");
		assertThat(status(testar(tokenDoDono()))).as("o 409 não consome o intervalo de 10 s").isEqualTo(409);
		assertThat(falsa.quantos()).isZero();
		assertThat(pedidosGravados()).isZero();
	}

	@Test
	void ca13_25_qa_o_403_e_o_401_vem_antes_do_409() {
		assertThat(status(testar(null))).isEqualTo(401);
		assertThat(status(testar(comFuncao("so-ver", "ver")))).isEqualTo(403);
	}
}
