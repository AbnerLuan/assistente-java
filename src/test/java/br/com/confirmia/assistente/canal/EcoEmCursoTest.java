package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA08.11, eco de envio em curso (D9, roteamento.py:43-60 e 390/415): o número B está enviando "oi" para cá (a falsa segura o
 * sendText); uma mensagem com esse texto chegando em A, de um telefone que A ainda não conhece, é ignorada como mensagem de
 * outro número do bot, sem pendente e sem tratamento; com outro texto, segue. A falsa só responde ao sendText depois de o
 * processamento da mensagem em A terminar, para a janela "em curso" existir de verdade.
 * Fonte: test_ca02_14_v2_corrida_entrega_antes_do_registro_*.
 */
@Timeout(90)
class EcoEmCursoTest extends BaseDoTratador {

	private static final String TELEFONE_DESCONHECIDO_DE_B = "5500000000020@s.whatsapp.net";
	private long beta;

	/** B (sem telefone nem LID gravados) envia {@code enviado} a {@code destino}; no meio do POST, A recebe {@code chegou} de {@code remetente}. */
	private void bEnviaEAChega(String destino, String enviado, String remetente, String chegou) {
		beta = semearNumero(inst("beta"), "Beta", 0, 1, "conectado", null, null);
		evo.instancia(inst("beta"), "open", null);
		var umaVez = new java.util.concurrent.atomic.AtomicBoolean();
		evo.antesDeResponderSendText((p, id) -> {
			// só o envio do cenário: a resposta da sentinela do aquietar() também passa por aqui
			if (!umaVez.compareAndSet(false, true)) {
				return;
			}
			postar(msg(remetente, id).texto(chegou));
			esperarAte(() -> eventosRegistrados(idPrincipal, id) == 1, 10);
			// dá tempo de a mensagem ser avaliada (fora do lock e, se passar, dentro dele)
			dormir(700);
		});
		var canalB = canal(beta);
		enviarComTrava(canalB, beta, destino, enviado, null);
	}

	// port: test_ca02_14_v2_corrida_entrega_antes_do_registro_com_autor_pelo_telefone / _lid_only
	@ParameterizedTest
	@ValueSource(strings = {JID1, LID1})
	void ca08_11_texto_igual_ao_do_envio_em_curso_de_outro_numero_e_ignorado_sem_pendente_nem_tratamento(String destino) {
		jdbc.sql("UPDATE numero SET bot_lid = ? WHERE id = ?").params(LID1, idPrincipal).update();
		bEnviaEAChega(destino, "oi", TELEFONE_DESCONHECIDO_DE_B, "oi");
		aquietar();
		assertThat(log.tem("INFO", "de outro número do bot na instância " + principal() + ": ignorada")).as(log.tudo()).isTrue();
		assertThat(contar("conversa", "numero_id = ? AND jid = ?", idPrincipal, TELEFONE_DESCONHECIDO_DE_B)).isZero();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios().stream().filter(e -> e.instancia().equals(principal()))).isEmpty();
	}

	@Test
	void ca08_11_com_outro_texto_a_mensagem_segue_o_caminho_normal() {
		bEnviaEAChega(JID1, "oi", TELEFONE_DESCONHECIDO_DE_B, "olá, tudo bem?");
		aquietar();
		assertThat(log.tem("INFO", "de outro número do bot na instância " + principal() + ": ignorada")).isFalse();
		// jid desconhecido, sem ser eco: vira pendente (spec 03)
		assertThat(contar("conversa", "numero_id = ? AND jid = ? AND autorizada = FALSE", idPrincipal, TELEFONE_DESCONHECIDO_DE_B)).isEqualTo(1);
	}

	@Test
	void ca08_11_o_envio_do_proprio_numero_com_o_mesmo_texto_nao_conta_como_outro_numero() {
		// A envia "oi" ao próprio telefone (chat consigo mesmo): a mensagem "oi" que chega em A não é de outro número
		autorizada(TELEFONE_DESCONHECIDO_DE_B);
		var umaVez = new java.util.concurrent.atomic.AtomicBoolean();
		evo.antesDeResponderSendText((p, id) -> {
			// só o envio do cenário: a resposta da sentinela do aquietar() também passa por aqui
			if (!umaVez.compareAndSet(false, true)) {
				return;
			}
			postar(msg(TELEFONE_DESCONHECIDO_DE_B, id).texto("oi"));
			esperarAte(() -> eventosRegistrados(idPrincipal, id) == 1, 10);
			dormir(700);
		});
		enviarComTrava(canal(idPrincipal), idPrincipal, JID1, "oi", null);
		aquietar();
		// numero_id == o do envio em curso: não é "outro número"; o key.id ainda não estava registrado, então a mensagem é tratada
		assertThat(log.tem("INFO", "de outro número do bot")).as(log.tudo()).isFalse();
		assertThat(cerebro.textos()).containsExactly("oi");
	}

	@Test
	void ca08_11_envio_de_b_para_outro_destino_nao_afeta_a() {
		autorizada(TELEFONE_DESCONHECIDO_DE_B);
		bEnviaEAChega(CLIENTE, "oi", TELEFONE_DESCONHECIDO_DE_B, "oi");
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().texto()).isEqualTo("oi");
	}

	@Test
	void ca08_11_em_grupo_o_destino_do_envio_e_o_proprio_grupo() {
		grupo(GRUPO, true);
		beta = semearNumero(inst("beta"), "Beta", 0, 1, "conectado", null, null);
		evo.instancia(inst("beta"), "open", null);
		var umaVez = new java.util.concurrent.atomic.AtomicBoolean();
		evo.antesDeResponderSendText((p, id) -> {
			// só o envio do cenário: a resposta da sentinela do aquietar() também passa por aqui
			if (!umaVez.compareAndSet(false, true)) {
				return;
			}
			// chega ao A num participant LID desconhecido, antes de o key.id do envio de B ser registrado
			postar(msg(GRUPO, id).participant("933333333333333@lid").texto("bom dia"));
			esperarAte(() -> eventosRegistrados(idPrincipal, id) == 1, 10);
			dormir(700);
		});
		enviarComTrava(canal(beta), beta, GRUPO, "bom dia", null);
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(log.tem("INFO", "de outro número do bot na instância " + principal() + ": ignorada")).isTrue();
	}

	@Test
	void ca08_11_depois_do_envio_o_registro_do_key_id_barra_o_mesmo_texto_so_por_id() {
		autorizada(TELEFONE_DESCONHECIDO_DE_B);
		beta = semearNumero(inst("beta"), "Beta", 0, 1, "conectado", null, null);
		evo.instancia(inst("beta"), "open", null);
		enviarComTrava(canal(beta), beta, JID1, "oi", null);
		assertThat(travas.emCurso()).isEmpty();
		// agora o texto "oi" chega de novo, com outro id: não há mais envio em curso, é mensagem de gente
		postar(msg(TELEFONE_DESCONHECIDO_DE_B).texto("oi"));
		esperarCerebro(1);
	}
}
