package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** QA da 13b (CA13.27): '%40' no caminho da URL: a situação mostra o que de fato é chamado e a mensagem da empresa com '@' volta intacta. */
@Timeout(120)
class IntegracaoComArrobaCodificadoTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, EmpresaFalsa.compartilhada().url() + "/base/%40foo/joao%40corp");
	}

	// port: test_spec17_integracao.py::test_v1_arroba_codificada_no_caminho_aceita / test_v2_url_chamada_e_a_mesma_mostrada_no_painel
	@Test
	void ca13_27_qa_a_url_mostrada_e_a_chamada_e_a_mensagem_com_arroba_volta_intacta() {
		String publica = "http://127.0.0.1:" + falsa.porta() + "/base/%40foo/joao%40corp/v1/responder";
		assertThat(corpo(lerSituacao(tokenDoDono())).get("url").asString()).isEqualTo(publica);
		String texto = "Olá, aqui é a empresa: joao@corp a@b.com @empresa %40 foo base";
		falsa.responderCom(p -> EmpresaFalsa.corpo(EmpresaFalsa.idDoPedido(p), "responder", Map.of("mensagens", List.of(texto))));
		var r = testar(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(corpo(r).get("mensagens").get(0).asString()).isEqualTo(texto);
		assertThat(texto(r)).doesNotContain("[credencial]");
		assertThat(falsa.pedidos().getFirst().alvo()).isEqualTo("/base/%40foo/joao%40corp/v1/responder");
	}
}
