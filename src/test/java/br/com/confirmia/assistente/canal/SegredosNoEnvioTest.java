package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA08.32 (garantia 5): com o log capturado em DEBUG (como o caplog do Python, texto cru), a apikey, o token do webhook e o texto
 * das mensagens enviadas não aparecem no log, em nenhum dos caminhos de envio e de falha. Valores sintéticos únicos.
 */
@Timeout(120)
class SegredosNoEnvioTest extends BaseDoTratador {

	private static final String TEXTO_ENVIADO = "TEXTO-ENVIADO-UNICO-7f3a9c";
	private static final String TEXTO_RECEBIDO = "TEXTO-RECEBIDO-UNICO-b81d42";

	private void semSegredoNoLog() {
		String tudo = log.tudo();
		assertThat(tudo).doesNotContain(EvolutionFalsa.CHAVE);
		assertThat(tudo).doesNotContain(SEGREDO_DO_WEBHOOK);
		assertThat(tudo).doesNotContain(tokenDoWebhook(principal()));
		assertThat(tudo).doesNotContain(tokenDoWebhook(inst("beta")));
		assertThat(tudo).doesNotContain(TEXTO_ENVIADO);
		assertThat(tudo).doesNotContain(TEXTO_RECEBIDO);
	}

	@Test
	void ca08_32_resposta_do_agente_sem_segredo_no_log() {
		autorizada(CLIENTE);
		cerebro.responder(TEXTO_ENVIADO);
		postar(msg(CLIENTE).texto(TEXTO_RECEBIDO));
		esperarEnvios(1);
		aquietar();
		assertThat(envios().getFirst().text()).isEqualTo(TEXTO_ENVIADO);
		semSegredoNoLog();
	}

	@Test
	void ca08_32_envios_que_falham_nao_vazam_apikey_nem_texto_nas_excecoes() {
		autorizada(CLIENTE);
		for (String modo : new String[]{"500", "400", "404", "302", "recusada", "nao_json", "sem_key_id", "key_numerico"}) {
			evo.falhar("sendtext", modo);
			enviar(canal(idPrincipal), idPrincipal, CLIENTE, TEXTO_ENVIADO + modo, null);
		}
		assertThat(log.tem("ERROR", "Falha ao enviar mensagem pela Evolution")).isTrue();
		semSegredoNoLog();
	}

	@Test
	void ca08_32_registro_que_falha_e_origem_descartada_nao_vazam() {
		PostgresDeTeste.gatilho("registro_falha", "BEFORE INSERT", "mensagem_enviada", null, "falha");
		enviar(canal(idPrincipal), idPrincipal, CLIENTE, TEXTO_ENVIADO, null);
		assertThat(log.tem("ERROR", "Falha ao registrar o envio")).isTrue();
		semSegredoNoLog();
	}

	@Test
	void ca08_32_download_e_transcricao_com_falha_nao_vazam() {
		autorizada(CLIENTE);
		evo.falhar("midia", "500");
		postar(msg(CLIENTE).audio(5));
		esperarEnvios(1);
		evo.curar("midia");
		transcritor.lancar(new IllegalStateException("whisper caiu com " + "sem-segredo"));
		postar(msg(CLIENTE).audio(5));
		esperarEnvios(2);
		semSegredoNoLog();
	}

	@Test
	void ca08_32_ids_do_bot_e_digitando_com_falha_nao_vazam() throws Exception {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(idPrincipal).update();
		evo.falhar("fetch", "500");
		canal(idPrincipal).idsDoBot();
		evo.falhar("presence", "500");
		try (var d = canal(idPrincipal).digitando(CLIENTE)) {
			esperarAte(() -> !evo.chamadas("presence").isEmpty(), 5);
		}
		semSegredoNoLog();
	}

	@Test
	void ca08_32_o_webhook_de_outro_perfil_e_o_token_nunca_aparecem_no_log() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE).texto(TEXTO_RECEBIDO));
		var r = postarJson(inst("beta"), msg(CLIENTE).texto("x").json());
		assertThat(status(r)).isIn(200, 401);
		aquietar();
		semSegredoNoLog();
	}
}
