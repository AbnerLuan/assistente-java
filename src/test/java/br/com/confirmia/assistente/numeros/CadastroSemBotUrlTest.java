package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA02.3 e CA02.8 com {@code BOT_URL_INTERNA} vazio: o webhook nem é tentado. */
@TestPropertySource(properties = "assistente.bot-url-interna-url=")
class CadastroSemBotUrlTest extends NumerosComEvolution {

	@Test
	void ca02_3_bot_url_vazio_da_201_com_false_grava_a_linha_e_nao_chama_a_evolution() {
		var r = cadastrar("b", "Atendimento 🛎️");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var c = corpo(r);
		assertThat(c.get("webhook_sincronizado").asBoolean()).isFalse();
		assertThat(c.get("instancia").asString()).isEqualTo("b");
		assertThat(c.get("apelido").asString()).isEqualTo("Atendimento 🛎️");
		assertThat(c.get("principal").asBoolean()).isFalse();
		assertThat(c.get("ativo").asBoolean()).isTrue();
		assertThat(c.get("status").asString()).isEqualTo("desconhecido");
		assertThat(c.get("conversas").asLong()).isZero();
		assertThat(linha("b")).isNotNull();
		assertThat(evo.chamadas("webhook")).isEmpty();
		assertThat(texto(r)).doesNotContain(TOKEN_DO_WEBHOOK.get("b")).doesNotContain(SEGREDO_DO_WEBHOOK);
		// port: test_ca02_9_post_201_sem_token_na_resposta
	}

	@Test
	void ca02_8_sincronizar_com_bot_url_vazio_da_502_evolution_indisponivel_sem_chamar_a_evolution() {
		long id = semearNumero("b");
		var r = sincronizar(id);
		espera502(r, "evolution_indisponivel");
		assertThat(evo.pedidos()).isEmpty();
		// port: test_sincronizar_webhook_sem_bot_url_502
	}
}
