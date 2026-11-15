package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CA02.3, CA02.8, CA02.9, CA02.10, CA02.11 e CA02.12 com a Evolution fora do ar: conexão recusada (porta fechada). */
class NumerosSemEvolutionTest extends NumerosSemEvolution {

	private static final String ANTES = "2026-10-12T08:00:00";

	@Test
	void ca02_3_cadastrar_com_a_evolution_recusando_da_201_com_false_e_a_linha_fica() {
		var r = cadastrar("b", "B");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("webhook_sincronizado").isBoolean()).isTrue();
		assertThat(corpo(r).get("webhook_sincronizado").asBoolean()).isFalse();
		assertThat(corpo(r).get("instancia").asString()).isEqualTo("b");
		assertThat(linha("b")).isNotNull();
		assertThat(texto(r)).doesNotContain(TOKEN_DO_WEBHOOK.get("b")).doesNotContain(SEGREDO_DO_WEBHOOK);
		// port: test_post_numero_evolution_fora_do_ar_201_com_sincronizado_false
	}

	@Test
	void ca02_8_sincronizar_com_a_evolution_recusando_da_502_evolution_indisponivel() {
		long id = semearNumero("b");
		espera502(sincronizar(id), "evolution_indisponivel");
		assertThat(texto(sincronizar(id))).doesNotContain(TOKEN_DO_WEBHOOK.get("b"));
		// port: test_sincronizar_webhook_por_numero (ConnectError)
	}

	@Test
	void ca02_9_status_com_a_evolution_recusando_da_502_e_nao_grava() {
		long id = semearNumero("b", "conectado", ANTES);
		var antes = linha(id);
		espera502(consultarStatus(id), "evolution_indisponivel");
		assertThat(linha(id)).isEqualTo(antes);
	}

	@Test
	void ca02_10_desconectar_com_a_evolution_recusando_da_502_nada_e_gravado_nem_na_memoria() {
		long id = semearNumero("b", "conectado", ANTES);
		var antes = linha(id);
		espera502(desconectar(id), "evolution_indisponivel");
		assertThat(linha(id)).isEqualTo(antes);
		assertThat(numeroDaLista(id).get("motivo").isNull()).isTrue();
		assertThat(numeroDaLista(id).get("status").asString()).isEqualTo("conectado");
	}

	@Test
	void ca02_11_excluir_com_a_evolution_recusando_da_502_e_o_numero_fica() {
		long id = semearNumero("b");
		var antes = linha(id);
		espera502(delete(id), "evolution_indisponivel");
		assertThat(linha(id)).isEqualTo(antes);
	}

	@Test
	void ca02_12_a_recusa_nao_vaza_a_url_nem_a_chave_nas_respostas() {
		long id = semearNumero("b");
		for (var r : new org.springframework.test.web.servlet.MvcResult[] { sincronizar(id), consultarStatus(id),
				desconectar(id), delete(id) }) {
			espera502(r, "evolution_indisponivel");
			assertThat(texto(r)).doesNotContain("127.0.0.1").doesNotContain(EvolutionFalsa.CHAVE)
				.doesNotContain("Connection refused").doesNotContain("refused");
		}
	}

	@Test
	void ca02_12_listar_e_atualizar_nao_dependem_da_evolution() {
		long id = semearNumero("b");
		assertThat(status(get("/api/numeros"))).isEqualTo(200);
		assertThat(status(patch(id, corpoJson("apelido", "Novo")))).isEqualTo(200);
	}
}
