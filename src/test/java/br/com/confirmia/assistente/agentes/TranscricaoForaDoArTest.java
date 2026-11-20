package br.com.confirmia.assistente.agentes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** CA10.16: o transcritor fora do ar (porta fechada do loopback) dá a resposta e o ERROR da spec 08. */
@Timeout(120)
class TranscricaoForaDoArTest extends BaseDoCerebro {

	private static final String FECHADA = ServidorLoopback.urlFechada();

	@DynamicPropertySource
	static void transcritorFora(DynamicPropertyRegistry registro) {
		registro.add("assistente.transcritor.url", () -> FECHADA);
	}

	@Test
	void ca10_16_transcritor_fora_do_ar_da_a_resposta_e_o_error_e_nao_chama_o_claude() {
		conversaCom(CLIENTE, agenteTres(SONNET));
		audioQueFalha();
		org.assertj.core.api.Assertions.assertThat(transcritor.pedidos()).isEmpty();
	}
}
