package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11a.5 (D3, D4): com o timeout padrão (TIMEOUT_CENTRAL = 10 s, central.py:40) o pedido desiste entre 10 e 11 s e os textos
 * dizem "10 s" (test_timeout_configurado). O profile de teste usa 1 s; aqui o contexto volta ao valor do Python.
 */
@Timeout(120)
class CentralTimeoutPadraoTest extends BaseDaCentral {

	@DynamicPropertySource
	static void padrao(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.timeout", "10s");
	}

	@Test
	void ca11a_5_o_timeout_configurado_e_10_segundos() {
		assertThat(config.timeout()).isEqualTo(Duration.ofSeconds(10));
	}

	// port: test_timeout_configurado
	@Test
	void ca11a_5_pelo_padrao_o_pedido_desiste_entre_10_e_11_segundos_e_o_texto_diz_10_s() {
		central.roteiro(Resp.silencio());
		long t0 = System.nanoTime();
		Exception e = falha("central_lancar", args("central_lancar"));
		double segundos = (System.nanoTime() - t0) / 1e9;
		assertThat(segundos).as("desistiu em %.2f s", segundos).isBetween(10.0, 11.5);
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).isEqualTo("A Central não respondeu em 10 s: " + CentralFalhasTest.TALVEZ_GRAVADO);
		assertThat(log.tem("WARNING", "Central POST /lancamentos: sem resposta em 10 s")).isTrue();
	}

	@Test
	void ca11a_5_resposta_lenta_de_3_segundos_ainda_vale_com_o_padrao() throws Exception {
		central.roteiro(Resp.json(200, "{\"texto\":\"devagar\"}").aposDormir(3000));
		assertThat(exec("central_resumo")).isEqualTo("devagar");
	}
}
