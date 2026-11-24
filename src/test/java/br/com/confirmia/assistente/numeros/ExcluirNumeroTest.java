package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA02.11: DELETE /api/numeros/{id} (PESSOAL). Depende de foreign_keys=ON (D4) para a cascata e o 409 de conversas. */
class ExcluirNumeroTest extends NumerosComEvolution {

	private static final String TEM_CONVERSAS = "O número tem conversas: desative-o (PATCH ativo=false) em vez de excluir";
	private static final String GANHOU_CONVERSAS = "O número ganhou conversas durante a exclusão: a conexão saiu do "
			+ "serviço de WhatsApp, desative-o (PATCH ativo=false)";

	private void filhas(long numeroId, String sufixo) {
		jdbc.sql("INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (?, ?, '2026-10-12T09:00:00')")
				.params(numeroId, "X-" + sufixo).update();
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (?, ?, '2026-10-12T09:00:00')")
				.params(numeroId, "BOT-" + sufixo).update();
		jdbc.sql("INSERT INTO atendimento_config (numero_id, atualizado_em) VALUES (?, '2026-10-12T09:00:00')")
				.params(numeroId).update();
	}

	private int contar(String tabela, long numeroId) {
		return jdbc.sql("SELECT count(*) FROM " + tabela + " WHERE numero_id = ?").param(numeroId).query(Integer.class)
				.single();
	}

	@Test
	void ca02_11_o_principal_da_409_sem_chamar_a_evolution() {
		var r = delete(idDoPrincipal);
		espera(r, 409, "O número principal não pode ser excluído");
		assertThat(evo.pedidos()).isEmpty();
		assertThat(linha(idDoPrincipal)).isNotNull();
		// o principal com conversas continua dando a mensagem do principal
		semearConversa(idDoPrincipal, JID_DO_BOT);
		espera(delete(idDoPrincipal), 409, "O número principal não pode ser excluído");
		// port: test_ca03_4_delete_do_principal_409
	}

	@Test
	void ca02_11_numero_com_conversa_da_409_sem_chamar_a_evolution() {
		long id = semearNumero("b");
		evo.instancia("b", "close", null);
		semearConversa(id, OUTRO_JID);
		var r = delete(id);
		espera(r, 409, TEM_CONVERSAS);
		assertThat(corpo(r).get("detail").asString()).contains("ativo");
		assertThat(evo.pedidos()).isEmpty();
		assertThat(evo.instancias()).containsKey("b");
		assertThat(linha(id)).isNotNull();
		// port: test_ca03_4_delete_com_conversas_409
	}

	@Test
	void ca02_11_numero_inativo_com_conversa_tambem_da_409() {
		long id = semearNumero("b", "B", 0, 0, "desconhecido", null, null);
		semearConversa(id, OUTRO_JID);
		jdbc.sql("UPDATE conversa SET autorizada = FALSE").update();
		espera(delete(id), 409, TEM_CONVERSAS);
		assertThat(linha(id)).isNotNull();
		// port: test_ca03_4_delete_com_conversa_inativo_tambem_409
	}

	@Test
	void ca02_11_sem_conversa_exclui_na_evolution_e_no_banco_com_as_filhas_em_cascata_e_responde_ok_true() {
		long id = semearNumero("b");
		long outro = semearNumero("outro");
		evo.instancia("b", "close", null);
		evo.instancia("outro", "close", null);
		filhas(id, "b");
		filhas(outro, "outro");
		var r = delete(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r)).isEqualTo(JSON.readTree("{\"ok\":true}"));
		var exclusao = evo.chamadas("delete");
		assertThat(exclusao).hasSize(1);
		assertThat(exclusao.getFirst().metodo()).isEqualTo("DELETE");
		assertThat(exclusao.getFirst().caminho()).isEqualTo("/instance/delete/b");
		assertThat(exclusao.getFirst().header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(evo.instancias()).doesNotContainKey("b").containsKey("outro");
		assertThat(linha(id)).isNull();
		for (String tabela : new String[]{"webhook_evento", "mensagem_enviada", "atendimento_config"}) {
			assertThat(contar(tabela, id)).as(tabela + " do excluído").isZero();
			assertThat(contar(tabela, outro)).as(tabela + " do outro").isEqualTo(1);
		}
		assertThat(linha(outro)).isNotNull();
		espera(delete(id), 404, "Número não encontrado");
		// port: test_delete_ok_exclui_na_evolution_e_no_bot_com_cascata
	}

	@Test
	void ca02_11_a_evolution_e_chamada_antes_de_o_banco_apagar() {
		long id = semearNumero("b");
		evo.instancia("b", "close", null);
		var visto = new ArrayList<Object>();
		evo.aoExcluir(nome -> visto.add(linha(id) == null ? "ja-apagado" : "ainda-no-banco"));
		assertThat(status(delete(id))).isEqualTo(200);
		assertThat(visto).containsExactly("ainda-no-banco");
	}

	@ParameterizedTest
	@ValueSource(strings = {"404", "nao_json", "vazio"})
	void ca02_11_404_da_evolution_conta_como_sucesso_e_2xx_sem_corpo_tambem(String modo) {
		long id = semearNumero("b");
		evo.falhar("delete", modo);
		assertThat(status(delete(id))).isEqualTo(200);
		assertThat(linha(id)).isNull();
	}

	@Test
	void ca02_11_instancia_que_ja_sumiu_da_evolution_exclui_no_banco() {
		long id = semearNumero("b");
		assertThat(status(delete(id))).isEqualTo(200);
		assertThat(linha(id)).isNull();
		// port: test_delete_instancia_ja_sumida_na_evolution_exclui_no_bot
	}

	@ParameterizedTest
	@CsvSource({"500,evolution_indisponivel", "403,evolution_indisponivel", "inesperado,evolution_indisponivel",
			"licenca,evolution_licenca", "licenca200,evolution_licenca", "licenca500,evolution_licenca"})
	void ca02_11_evolution_fora_da_502_e_o_numero_fica_com_as_filhas(String modo, String erro) {
		long id = semearNumero("b");
		evo.instancia("b", "close", null);
		filhas(id, "b");
		evo.falhar("delete", modo);
		var antes = linha(id);
		var r = delete(id);
		espera502(r, erro);
		assertThat(texto(r)).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.qr(999999));
		assertThat(linha(id)).isEqualTo(antes);
		assertThat(contar("webhook_evento", id)).isEqualTo(1);
		assertThat(contar("mensagem_enviada", id)).isEqualTo(1);
		// port: test_ca03_7_rotas_com_evolution_fora_502_nada_gravado (delete)
	}

	@Test
	void ca02_11_conversa_criada_entre_a_checagem_e_o_delete_da_409_ganhou_conversas() {
		long id = semearNumero("b");
		evo.instancia("b", "close", null);
		filhas(id, "b");
		evo.aoExcluir(nome -> semearConversa(id, OUTRO_JID));
		var r = delete(id);
		espera(r, 409, GANHOU_CONVERSAS);
		// a exclusão na Evolution não é desfeita (como no Python); o número e as filhas ficam
		assertThat(evo.instancias()).doesNotContainKey("b");
		assertThat(evo.chamadas("delete")).hasSize(1);
		assertThat(linha(id)).isNotNull();
		assertThat(contar("webhook_evento", id)).isEqualTo(1);
		assertThat(contar("mensagem_enviada", id)).isEqualTo(1);
		assertThat(contar("conversa", id)).isEqualTo(1);
		// port: test_delete_conversa_nasce_durante_a_exclusao_409
	}

	@Test
	void ca02_11_depois_do_409_ganhou_conversas_um_novo_delete_da_409_de_conversas() {
		long id = semearNumero("b");
		evo.instancia("b", "close", null);
		evo.aoExcluir(nome -> semearConversa(id, OUTRO_JID));
		espera(delete(id), 409, GANHOU_CONVERSAS);
		evo.aoExcluir(null);
		espera(delete(id), 409, TEM_CONVERSAS);
	}

	@Test
	void ca02_11_numero_inexistente_da_404_sem_chamar_a_evolution() {
		espera(delete(987654), 404, "Número não encontrado");
		espera(delete(MAIOR_INTEGER), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_11_excluir_um_numero_nao_toca_a_instancia_de_outro() {
		long id = semearNumero("b");
		semearNumero("c");
		evo.instancia("b", "close", null);
		evo.instancia("c", "open", JID_DO_BOT);
		assertThat(status(delete(id))).isEqualTo(200);
		assertThat(evo.pedidos()).extracting(p -> p.caminho()).containsExactly("/instance/delete/b");
		assertThat(evo.instancias().get("c").estado).isEqualTo("open");
		assertThat(linha("c")).isNotNull();
	}
}
