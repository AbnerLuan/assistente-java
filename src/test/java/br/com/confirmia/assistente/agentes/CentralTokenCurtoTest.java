package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11a.9 (D9): token de menos de 8 caracteres ("abc12"): só a ocorrência inteira é trocada, nunca um pedaço, e as mensagens
 * próprias do assistente ficam intactas. (A parte de log: o TokenNoLog só troca o valor de 8 ou mais caracteres.)
 */
@Timeout(180)
class CentralTokenCurtoTest extends BaseDaCentral {

	@DynamicPropertySource
	static void tokenCurto(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central-token", "abc12");
	}

	// port: test_v3_sem_token_curto_so_troca_inteiro
	@Test
	void ca11a_9_token_curto_so_troca_a_ocorrencia_inteira() throws Exception {
		central.roteiro(Resp.json(200, Map.of("texto", "abc1 abc12 abc123")));
		assertThat(exec("central_resumo")).isEqualTo("abc1 [token] [token]3");
	}

	@Test
	void ca11a_9_token_curto_no_erro_mantem_a_classe_e_o_texto_proprio() {
		central.roteiro(Resp.json(500, Map.of("erro", "x", "mensagem", "falhou com abc12 e abc1")));
		Exception e = falha("central_lancar", args("central_lancar"));
		assertThat(e.getMessage()).isEqualTo("falhou com [token] e abc1 A Central falhou (HTTP 500): " + CentralFalhasTest.TALVEZ_GRAVADO);
		assertThat(ehIncerto(e)).isTrue();
	}

	@Test
	void ca11a_9_as_mensagens_proprias_ficam_intactas_com_token_curto() {
		var s = emTurno(mid("CURTO"), lancar(), desfazer());
		assertThat((String) s.get(0)).doesNotContain("[token]").contains("central_desfazer");
		assertThat((String) s.get(1)).isEqualTo("Desfeito na Central: Despesa desfeita.");
	}

	@Test
	void ca11a_9_o_pedido_usa_o_token_curto_no_bearer() throws Exception {
		exec("central_resumo");
		assertThat(primeiroPedido().header("authorization")).isEqualTo("Bearer abc12");
	}
}
