package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CA02.8: POST /api/numeros/{id}/sincronizar-webhook (PESSOAL). */
class SincronizarWebhookTest extends NumerosComEvolution {

	@Test
	void ca02_8_com_o_webhook_feito_da_200_ok_true_com_o_corpo_e_o_token_do_python() {
		long id = semearNumero("b");
		var r = sincronizar(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r)).isEqualTo(JSON.readTree("{\"ok\":true}"));
		assertThat(evo.pedidos()).hasSize(1);
		var p = evo.pedidos().getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/webhook/set/b");
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(p.json()).isEqualTo(corpoEsperadoDoWebhook("b"));
		assertThat(texto(r)).doesNotContain(TOKEN_DO_WEBHOOK.get("b"));
	}

	@Test
	void ca02_8_repetir_e_idempotente_mesmo_corpo_mesmo_token() {
		long id = semearNumero("b");
		for (int i = 0; i < 3; i++) {
			assertThat(status(sincronizar(id))).isEqualTo(200);
		}
		var corpos = evo.chamadas("webhook").stream().map(p -> p.json()).toList();
		assertThat(corpos).hasSize(3).allSatisfy(c -> assertThat(c).isEqualTo(corpoEsperadoDoWebhook("b")));
		assertThat(linha(id)).containsEntry("status", "desconhecido");
	}

	@Test
	void ca02_8_numero_inativo_tambem_sincroniza() {
		long id = semearNumero("b", "B", 0, 0, "desconhecido", null, null);
		assertThat(status(sincronizar(id))).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = { "500", "403", "404", "licenca", "licenca500", "inesperado" })
	void ca02_8_evolution_com_erro_da_502_evolution_indisponivel_sem_vazar_o_corpo_do_erro(String modo) {
		long id = semearNumero("b");
		evo.falhar("webhook", modo);
		var r = sincronizar(id);
		espera502(r, "evolution_indisponivel");
		assertThat(texto(r)).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.qr(999999))
			.doesNotContain(TOKEN_DO_WEBHOOK.get("b")).doesNotContain(EvolutionFalsa.CHAVE);
		assertThat(evo.pedidos()).extracting(p -> p.caminho()).containsExactly("/webhook/set/b");
		assertThat(linha(id)).containsEntry("status", "desconhecido");
		// port: test_sincronizar_webhook_por_numero (500, 400 ecoando a URL)
	}

	@ParameterizedTest
	@ValueSource(strings = { "nao_json", "vazio" })
	void ca02_8_2xx_sem_corpo_util_conta_como_sucesso_o_webhook_set_nao_le_o_corpo(String modo) {
		long id = semearNumero("b");
		evo.falhar("webhook", modo);
		var r = sincronizar(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		// Quebra: a Evolution devolvendo 200 com corpo vazio
	}

	@Test
	void ca02_8_numero_inexistente_da_404_sem_chamar_a_evolution() {
		espera(sincronizar(987654), 404, "Número não encontrado");
		espera(sincronizar(MAIOR_INTEGER), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_8_o_webhook_so_leva_o_pedido_da_instancia_certa() {
		long a = semearNumero("b");
		semearNumero("c");
		assertThat(status(sincronizar(a))).isEqualTo(200);
		assertThat(evo.pedidos()).extracting(p -> p.caminho()).containsExactly("/webhook/set/b");
		assertThat(evo.webhook("c")).isNull();
	}

	/** LENTO DE PROPÓSITO: ~10 s. O timeout do webhook/set é de 10 s (numeros.TIMEOUT_WEBHOOK_SET). */
	@Test
	@Timeout(60)
	void ca02_8_evolution_lenta_estoura_o_timeout_de_10s_e_da_502() {
		long id = semearNumero("b");
		evo.atrasar("webhook", 13_000);
		long inicio = System.nanoTime();
		var r = sincronizar(id);
		var gasto = Duration.ofNanos(System.nanoTime() - inicio);
		espera502(r, "evolution_indisponivel");
		assertThat(gasto).as("desistiu em ~10 s, não esperou os 13 s da Evolution").isBetween(Duration.ofSeconds(9),
				Duration.ofMillis(12_500));
		assertThat(new ArrayList<>(evo.pedidos())).hasSize(1);
	}
}
