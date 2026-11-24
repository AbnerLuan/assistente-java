package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.whatsapp.Envio;

/**
 * CA08.31 (garantia 4, D15): o webhook nunca falha para a Evolution. Envio que falha, exceção no tratador, cérebro que lança e
 * Evolution fora nunca mudam o 200 {"ok": true}; o lock e a fila são soltos. NaN, Infinity e -Infinity crus no corpo são
 * processados como no Python (json.loads). Fonte: test_webhook_excecao_no_destino_nao_vaza_e_solta_o_lock,
 * test_audio_nan_cru_no_json, test_audio_longo_recusado (Infinity).
 */
@Timeout(90)
class WebhookSempre200Test extends BaseDoTratador {

	// port: test_webhook_excecao_no_destino_nao_vaza_e_solta_o_lock
	@Test
	void ca08_31_cerebro_que_lanca_nao_muda_o_200_e_solta_o_lock_e_a_fila() {
		autorizada(CLIENTE);
		cerebro.lancar(new IllegalStateException("cérebro caiu"));
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		esperarAte(() -> log.tem("ERROR", "Falha ao processar o webhook da instância " + principal()), 10);
		esperarAte(() -> locks.quantos() == 0, 10);
		cerebro.responder("voltei");
		postar(msg(CLIENTE).texto("oi de novo"));
		esperarEnvios(1);
		assertThat(envios().getFirst().text()).isEqualTo("voltei");
		assertThat(cerebro.chamadas()).hasSize(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"500", "400", "404", "302", "recusada", "nao_json", "sem_key_id"})
	void ca08_31_envio_que_falha_nunca_muda_o_200_e_a_conversa_segue(String modo) {
		long c = autorizada(CLIENTE);
		evo.falhar("sendtext", modo);
		postar(msg(CLIENTE).texto("ANOTAR a"));
		esperarAte(() -> fatos(c).size() == 1, 10);
		esperarEnvios(1);
		evo.curar("sendtext");
		postar(msg(CLIENTE).texto("ANOTAR b"));
		esperarAte(() -> fatos(c).size() == 2, 10);
		assertThat(fatos(c)).containsExactly("a", "b");
		esperarAte(() -> locks.quantos() == 0 && travas.quantas() == 0, 10);
	}

	@Test
	void ca08_31_corpo_que_nao_e_json_ou_malformado_continua_200() {
		autorizada(CLIENTE);
		for (String corpo : new String[]{"{", "", "[]", "\"x\"", "{\"data\":{\"key\":", "NaN", "{\"data\": NaN}"}) {
			var r = postarJson(principal(), corpo);
			assertThat(status(r)).as(corpo).isEqualTo(200);
			assertThat(texto(r).replace(" ", "")).isEqualTo("{\"ok\":true}");
		}
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_audio_nan_cru_no_json
	@Test
	void ca08_31_nan_cru_no_json_e_processado_como_no_python() {
		autorizada(CLIENTE);
		assertThat(respostaA(msg(CLIENTE).audio(Msg.cru("NaN")))).isEqualTo(AudioNoTratadorTest.NAO_ENTENDI);
		assertThat(msg(CLIENTE).audio(Msg.cru("NaN")).json()).contains("NaN").doesNotContain("\"NaN\"");
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_31_infinity_e_menos_infinity_crus_no_json() {
		autorizada(CLIENTE);
		assertThat(respostaA(msg(CLIENTE).audio(Msg.cru("Infinity")))).isEqualTo(AudioNoTratadorTest.LONGO);
		assertThat(respostaA(msg(CLIENTE).audio(Msg.cru("-Infinity")))).isEqualTo(AudioNoTratadorTest.NAO_ENTENDI);
		assertThat(msg(CLIENTE).audio(Msg.cru("-Infinity")).json()).contains("-Infinity");
		assertThat(evo.chamadas("midia")).isEmpty();
	}

	@Test
	void ca08_31_nan_em_outro_campo_nao_derruba_a_mensagem_de_texto() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).texto("oi").timestamp(Msg.cru("NaN")));
		esperarCerebro(1);
		assertThat(cerebro.chamadas().getFirst().entrada().paraServico().get("timestamp")).isNull();
		postar(msg(CLIENTE).texto("oi 2").timestamp(Msg.cru("Infinity")));
		esperarCerebro(2);
	}

	@Test
	void ca08_31_evolution_fora_do_ar_na_rajada_nao_derruba_o_processamento_seguinte() {
		long c = autorizada(CLIENTE);
		evo.falhar("fetch", "500");
		evo.falhar("sendtext", "recusada");
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(idPrincipal).update();
		for (int i = 0; i < 4; i++) {
			postar(msg(CLIENTE).texto("ANOTAR r" + i));
		}
		esperarAte(() -> fatos(c).size() == 4, 20);
		assertThat(contar("webhook_evento", "numero_id = ?", idPrincipal)).isEqualTo(4);
	}
}
