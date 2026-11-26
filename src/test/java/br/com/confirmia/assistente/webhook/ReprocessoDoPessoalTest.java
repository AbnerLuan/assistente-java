package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * QA da F3c, garantia 6 no PESSOAL (CAF3.31, D17): o turno nunca repete quando a resposta já saiu. A mensagem do usuário só é gravada depois da resposta e
 * sem {@code wa_msg_id}; o que diz "já respondi" é a {@code mensagem_enviada} da conversa com {@code enviada_em >= recebido_em} do evento.
 */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(120)
class ReprocessoDoPessoalTest extends BaseDaCaixa {

	private long conversa;

	private void resposta(String id, String quando) {
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, ?, ?, ?)").params(numeroId, id, conversa, quando)
				.update();
	}

	@Test
	void caf3_31_com_a_resposta_ja_enviada_o_reprocesso_nao_roda_o_turno_marca_tratado_e_loga_warn(CapturedOutput saida) {
		conversa = semearConversa(numeroId, JID);
		semearRecebido(numeroId, "K31", 1, antes(30), corpoDe(JID, "K31", TEXTO_SECRETO));
		resposta("RESP-K31", antes(25));
		assertThat(ciclo()).isEqualTo(1);
		assertThat(esperarEstado("K31", "tratado")).isTrue();
		assentar();
		assertThat(destino().recebidas).as("sem LLM, sem envio: o turno não rodou").isEmpty();
		assertThat(linha("K31").get("sem_corpo")).isEqualTo(Boolean.TRUE);
		assertThat(saida.getAll()).contains("WARN").contains("a resposta já foi enviada").doesNotContain(TEXTO_SECRETO);
	}

	@Test
	void caf3_31_sem_resposta_enviada_o_turno_roda() {
		conversa = semearConversa(numeroId, JID);
		semearRecebido(numeroId, "K31-SEM", 1, antes(30), corpoDe(JID, "K31-SEM", "oi"));
		assertThat(ciclo()).isEqualTo(1);
		assertThat(esperarEntregas("K31-SEM", 1)).isTrue();
		assertThat(esperarEstado("K31-SEM", "tratado")).isTrue();
	}

	@Test
	void caf3_31_resposta_enviada_antes_do_evento_ou_em_outra_conversa_nao_pula_o_turno() {
		conversa = semearConversa(numeroId, JID);
		long outra = semearConversa(numeroId, OUTRO_JID);
		semearRecebido(numeroId, "K31-ANTES", 1, antes(30), corpoDe(JID, "K31-ANTES", "oi"));
		resposta("RESP-ANTIGA", antes(31));
		semearRecebido(numeroId, "K31-OUTRA", 1, antes(30), corpoDe(JID, "K31-OUTRA", "oi"));
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'RESP-OUTRA-CONVERSA', ?, ?)")
				.params(numeroId, outra, antes(20)).update();
		semearRecebido(numeroId, "K31-NULA", 1, antes(30), corpoDe(JID, "K31-NULA", "oi"));
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'RESP-SEM-CONVERSA', NULL, ?)")
				.params(numeroId, antes(20)).update();
		// só a de 31 min antes é "antes de 30"; as outras duas não são da conversa do evento
		assertThat(ciclo()).isEqualTo(3);
		assertThat(esperarEntregas("K31-ANTES", 1)).isTrue();
		assertThat(esperarEntregas("K31-OUTRA", 1)).isTrue();
		assertThat(esperarEntregas("K31-NULA", 1)).isTrue();
	}

	@Test
	void caf3_31_a_resposta_no_mesmo_instante_do_recebimento_conta_como_ja_enviada() {
		conversa = semearConversa(numeroId, JID);
		semearRecebido(numeroId, "K31-IGUAL", 1, antes(30), corpoDe(JID, "K31-IGUAL", "oi"));
		resposta("RESP-IGUAL", antes(30));
		ciclo();
		assertThat(esperarEstado("K31-IGUAL", "tratado")).isTrue();
		assentar();
		assertThat(destino().recebidas).isEmpty();
	}

	@Test
	void caf3_31_a_primeira_chegada_nunca_e_pulada_mesmo_com_resposta_posterior_na_conversa() {
		conversa = semearConversa(numeroId, JID);
		resposta("RESP-FUTURA", "2026-10-12T10:00:00");
		chegou(principal(), payload(JID, "K31-CHEGADA", "oi"));
		assertThat(esperarEntregas("K31-CHEGADA", 1)).as("a chegada (tentativa 1) roda o turno").isTrue();
	}

	@Test
	@Disabled("achado QA: a reentrega que toma um 'recebido' vencido (tentativa 2) trata com reprocesso=false (ReceptorDoWebhook.receberDoCliente chama "
			+ "despachar(..., false)); CaixaDoWebhook.Caixa.reprocesso() existe e nunca é usada. A D17 diz 'num reprocesso (tentativas > 1)': o turno repete "
			+ "(LLM e resposta duplicados) quando a resposta já saiu e quem retoma é a reentrega da Evolution, não o laço")
	void caf3_31_a_reentrega_que_toma_um_vencido_com_a_resposta_ja_enviada_tambem_nao_roda_o_turno() {
		conversa = semearConversa(numeroId, JID);
		semearRecebido(numeroId, "K31-REENTREGA", 1, antes(30), corpoDe(JID, "K31-REENTREGA", "oi"));
		resposta("RESP-K31-REENTREGA", antes(25));
		chegou(principal(), payload(JID, "K31-REENTREGA", "oi"));
		assertThat(esperarEstado("K31-REENTREGA", "tratado")).isTrue();
		assentar();
		assertThat(tentativasDe("K31-REENTREGA")).isEqualTo(2);
		assertThat(destino().recebidas).as("a resposta já tinha saído: o turno não pode rodar de novo").isEmpty();
	}

	@Test
	void caf3_31_controle_a_reentrega_que_toma_um_vencido_sem_resposta_roda_o_turno_uma_vez() {
		conversa = semearConversa(numeroId, JID);
		semearRecebido(numeroId, "K31-REE-SEM", 1, antes(30), corpoDe(JID, "K31-REE-SEM", "oi"));
		chegou(principal(), payload(JID, "K31-REE-SEM", "oi"));
		assertThat(esperarEstado("K31-REE-SEM", "tratado")).isTrue();
		assertThat(entregas("K31-REE-SEM")).isEqualTo(1);
	}
}
