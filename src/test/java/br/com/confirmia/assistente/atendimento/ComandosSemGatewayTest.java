package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** CA13.34 sem o gateway ligado (transporte síncrono): o comando responde {@code indisponivel} e nada vai à empresa. */
@Timeout(120)
class ComandosSemGatewayTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		sincrono(registro);
	}

	// port: test_spec27_comandos.py::test_ca27_16_sem_gateway
	@Test
	void ca13_34_sem_o_gateway_ligado_responde_indisponivel_e_nao_chama_a_empresa() {
		config(numA, "papel", "comandos");
		postar("atend-a", msg(B_JID, "SEM-GW-1").texto("adiciona na lista: teste 20").push("Colaborador Teste"));
		esperarAte(() -> contar("atendimento_comando", "concluido_em IS NOT NULL") == 1, 30);
		assertThat(jdbc.sql("SELECT desfecho FROM atendimento_comando").query(String.class).single()).isEqualTo("indisponivel");
		assertThat(envios()).extracting(e -> e.text()).containsExactly(ComandosDoColaborador.INDISPONIVEL);
		assertThat(falsa.quantos()).isZero();
		assertThat(gwFalso.integracoes()).isEmpty();
	}
}
