package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** CA10.8: conexão recusada (porta fechada do loopback) dá 3 pedidos (2 retentativas) e 2 esperas de backoff, sem gravar nada. */
@Timeout(120)
class ConexaoRecusadaDaAnthropicTest extends BaseDoCerebro {

	@DynamicPropertySource
	static void anthropicFora(DynamicPropertyRegistry registro) {
		sobrescreverUrlDaAnthropic(ServidorLoopback.urlFechada());
	}

	@Test
	void ca10_8_conexao_recusada_tenta_3_vezes_com_2_esperas_e_responde_o_aviso() {
		long conversa = conversaCom(CLIENTE, agenteTres(SONNET));
		falar(CLIENTE, "oi");
		assertThat(claude.pedidos()).as("a falsa não foi chamada: a URL é a porta fechada").isEmpty();
		var esperas = espera.esperas();
		assertThat(esperas).hasSize(2);
		assertThat(esperas.get(0)).isBetween(Duration.ofMillis(375), Duration.ofMillis(500));
		assertThat(esperas.get(1)).isBetween(Duration.ofMillis(750), Duration.ofMillis(1000));
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).isTrue();
	}
}
