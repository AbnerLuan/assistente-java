package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** CA10.16: TRANSCRITOR_URL vazia (o padrão) dá a resposta e o ERROR da spec 08, sem nenhum pedido a lugar nenhum. */
@Timeout(120)
class TranscricaoSemUrlTest extends BaseDoCerebro {

	@DynamicPropertySource
	static void semUrl(DynamicPropertyRegistry registro) {
		registro.add("assistente.transcritor.url", () -> "");
	}

	@Test
	void ca10_16_url_vazia_da_a_resposta_e_o_error_sem_pedido_nenhum() {
		conversaCom(CLIENTE, agenteTres(SONNET));
		audioQueFalha();
		assertThat(transcritor.pedidos()).isEmpty();
	}
}
