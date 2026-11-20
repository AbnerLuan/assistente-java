package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * CA05.2 / D3 no contexto padrão (sem PAINEL_MASTER_SECRET nem PAINEL_OUTRO_URL): {@code outro_painel} é
 * {@code false}, e o status não traz URL nem nome de variável. Portado de test_ca09_8_desligado_status_false.
 */
class OutroPainelNoStatusDesligadoTest extends BaseDePainel {

	@Test
	void ca05_2_sem_as_variaveis_outro_painel_e_false_e_nada_do_painel_aparece() {
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("outro_painel").isBoolean()).isTrue();
		assertThat(corpo(r).get("outro_painel").asBoolean()).isFalse();
		assertThat(chaves(corpo(r))).doesNotContain("url", "outro_painel_url");
		assertThat(texto(r)).doesNotContain("PAINEL").doesNotContain("passe");
	}
}
