package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** QA da 13b: a empresa fora do ar (porta fechada no loopback) no "Testar integração". */
@Timeout(120)
class IntegracaoConexaoRecusadaTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincronoCom(registro, "http://127.0.0.1:" + ServidorFalso.portaFechada() + "/base");
	}

	// port: test_spec17_integracao.py::test_ca17_4_conexao_recusada_tenta_de_novo_com_o_mesmo_pedido_id
	@Test
	void ca13_30_conexao_recusada_vira_ok_false_em_portugues_sem_500_e_gasta_o_intervalo() {
		var r = testar(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ok").asBoolean()).isFalse();
		assertThat(corpo(r).get("erro").asString()).startsWith("não foi possível conectar ao endpoint");
		assertThat(corpo(r).get("http_status").isNull()).isTrue();
		assertThat(status(testar(tokenDoDono()))).as("a falha também consome os 10 s").isEqualTo(429);
		assertThat(pedidosGravados()).isZero();
		assertThat(log.tudo().lines().collect(Collectors.joining())).doesNotContain("Traceback");
	}
}
