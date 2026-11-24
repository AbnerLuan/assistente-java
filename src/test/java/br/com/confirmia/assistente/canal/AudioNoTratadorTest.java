package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.webhook.TranscricaoIndisponivel;

/**
 * CA08.19 (D10 passo 7, D11): áudio. Duração ausente, não numérica, bool, negativa ou NaN responde "Não consegui entender"
 * sem baixar; acima de 120 s (ou Infinity) responde "Áudio longo demais" sem baixar; senão baixa uma vez, chama o Transcritor
 * e entrega a transcrição ao destino. Fonte: roteamento.py:484-512, test_volta1.py, test_webhook.py.
 */
@Timeout(90)
class AudioNoTratadorTest extends BaseDoTratador {

	static final String NAO_ENTENDI = "Não consegui entender o áudio. Tenta de novo ou escreve.";
	static final String LONGO = "Áudio longo demais: o máximo é 2 minutos. Manda um mais curto ou escreve.";

	private void semDownloadNemCerebro() {
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(transcritor.recebidos()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	static List<Object> invalidas() {
		return Arrays.asList("30", "30.5", "", " ", true, false, null, List.of(), java.util.Map.of(), -5, -0.1,
				BaseDeEnvio.Msg.cru("NaN"), BaseDeEnvio.Msg.cru("-Infinity"), "NaN", "Infinity");
	}

	// port: test_audio_duracao_invalida_nao_baixa_e_avisa, test_audio_segundos_estranhos, test_audio_nan_cru_no_json
	@ParameterizedTest
	@MethodSource("invalidas")
	void ca08_19_duracao_invalida_nao_baixa_e_avisa(Object segundos) {
		autorizada(CLIENTE);
		assertThat(respostaA(msg(CLIENTE).audio(segundos))).isEqualTo(NAO_ENTENDI);
		aquietar();
		assertThat(envios()).hasSize(1);
		semDownloadNemCerebro();
	}

	// port: test_audio_sem_duracao_nao_burla_limite
	@Test
	void ca08_19_audio_sem_duracao_nao_burla_o_limite() {
		autorizada(CLIENTE);
		assertThat(respostaA(msg(CLIENTE).audioSemDuracao())).isEqualTo(NAO_ENTENDI);
		assertThat(respostaA(msg(CLIENTE).cru(java.util.Map.of("audioMessage", java.util.Collections.singletonMap("x", null)), "audioMessage")))
				.isEqualTo(NAO_ENTENDI);
		assertThat(respostaA(msg(CLIENTE).cru(java.util.Map.of(), "audioMessage"))).isEqualTo(NAO_ENTENDI);
		semDownloadNemCerebro();
	}

	static List<Object> longas() {
		return Arrays.asList(120.01, 121, BaseDeEnvio.Msg.cru("Infinity"), BaseDeEnvio.Msg.cru("1000000000000000000000000000000"));
	}

	// port: test_audio_longo_recusado
	@ParameterizedTest
	@MethodSource("longas")
	void ca08_19_acima_de_120_segundos_ou_infinity_recusa_sem_baixar(Object segundos) {
		autorizada(CLIENTE);
		assertThat(respostaA(msg(CLIENTE).audio(segundos))).isEqualTo(LONGO);
		aquietar();
		assertThat(envios()).hasSize(1);
		semDownloadNemCerebro();
	}

	static List<Object> validas() {
		return Arrays.asList(0.5, 30.0, 119.9, 120, 120.0, 1, 0, 3.7);
	}

	// port: test_audio_duracao_valida_baixa e test_audio_zero_segundos
	@ParameterizedTest
	@MethodSource("validas")
	void ca08_19_duracao_valida_baixa_uma_vez_transcreve_e_entrega_ao_destino(Object segundos) {
		autorizada(CLIENTE);
		evo.midia("bytes-do-audio".getBytes());
		transcritor.devolver("texto do áudio");
		postar(msg(CLIENTE).audio(segundos));
		esperarCerebro(1);
		assertThat(evo.chamadas("midia")).hasSize(1);
		assertThat(transcritor.recebidos()).hasSize(1);
		assertThat(new String(transcritor.recebidos().getFirst())).isEqualTo("bytes-do-audio");
		var e = cerebro.chamadas().getFirst().entrada();
		assertThat(e.texto()).isEqualTo("texto do áudio");
		assertThat(e.tipo()).isEqualTo("audio");
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca08_19_o_download_leva_a_key_da_mensagem() {
		autorizada(CLIENTE);
		postar(msg(CLIENTE, "AUD-1").audio(5));
		esperarCerebro(1);
		var key = evo.chamadas("midia").getFirst().json().get("message").get("key");
		assertThat(key.get("id").asString()).isEqualTo("AUD-1");
		assertThat(key.get("remoteJid").asString()).isEqualTo(CLIENTE);
	}

	// port: test_audio_transcricao_vazia
	@Test
	void ca08_19_transcricao_vazia_responde_nao_consegui() {
		autorizada(CLIENTE);
		transcritor.devolver("");
		assertThat(respostaA(msg(CLIENTE).audio(5))).isEqualTo(NAO_ENTENDI);
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_audio_falha_na_transcricao
	@Test
	void ca08_19_falha_na_transcricao_loga_error_e_responde_nao_consegui() {
		autorizada(CLIENTE);
		transcritor.lancar(new IllegalStateException("whisper caiu"));
		assertThat(respostaA(msg(CLIENTE).audio(5))).isEqualTo(NAO_ENTENDI);
		assertThat(log.tem("ERROR", "Falha ao baixar ou transcrever o áudio")).as(log.tudo()).isTrue();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	@Test
	void ca08_19_falha_no_download_tambem_responde_nao_consegui() {
		autorizada(CLIENTE);
		evo.falhar("midia", "500");
		assertThat(respostaA(msg(CLIENTE).audio(5))).isEqualTo(NAO_ENTENDI);
		assertThat(log.tem("ERROR", "Falha ao baixar ou transcrever o áudio")).isTrue();
		assertThat(transcritor.recebidos()).isEmpty();
	}

	@Test
	void ca08_19_download_vazio_nao_chama_o_transcritor_e_responde_nao_consegui() {
		autorizada(CLIENTE);
		evo.corpoDaMidia("{\"base64\":\"\"}");
		assertThat(respostaA(msg(CLIENTE).audio(5))).isEqualTo(NAO_ENTENDI);
		assertThat(transcritor.recebidos()).isEmpty();
	}

	// port: test_transcricao_multilinha_em_grupo_fica_recuada e test_individual_audio_multilinha_sem_recuo
	@Test
	void ca08_19_transcricao_multilinha_e_recuada_em_grupo_e_intacta_no_individual() {
		grupo(GRUPO, true);
		autorizada(CLIENTE);
		transcritor.devolver("linha 1\nlinha 2");
		postar(msg(GRUPO).participant(MEMBRO).audio(5));
		postar(msg(CLIENTE).audio(5));
		esperarCerebro(2);
		var por = new java.util.HashMap<String, String>();
		cerebro.chamadas().forEach(c -> por.put(c.entrada().jid(), c.entrada().texto()));
		assertThat(por.get(GRUPO)).isEqualTo("linha 1\n  linha 2");
		assertThat(por.get(CLIENTE)).isEqualTo("linha 1\nlinha 2");
	}

	// port: test_transcricao_so_quebras_em_grupo_avisa_e_nao_chama_claude
	@Test
	void ca08_19_transcricao_so_de_quebras_em_grupo_responde_nao_consegui() {
		grupo(GRUPO, true);
		transcritor.devolver("\n\n \n");
		assertThat(respostaA(msg(GRUPO).participant(MEMBRO).audio(5))).isEqualTo(NAO_ENTENDI);
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios().getFirst().number()).isEqualTo(GRUPO);
	}

	@Test
	void ca08_19_com_o_transcritor_padrao_indisponivel_a_resposta_e_nao_consegui() {
		// o double lança o mesmo erro que o padrão da spec 08 (D11)
		autorizada(CLIENTE);
		transcritor.lancar(new TranscricaoIndisponivel());
		assertThat(respostaA(msg(CLIENTE).audio(5))).isEqualTo(NAO_ENTENDI);
		assertThat(log.tem("ERROR", "Falha ao baixar ou transcrever o áudio")).isTrue();
	}

	@Test
	void ca08_19_audio_de_destino_agente_inativo_ou_sem_destino_nao_baixa() {
		conversa(idPrincipal, CLIENTE, "individual", 1, null, null, 0, null);
		postar(msg(CLIENTE).audio(5));
		esperarAte(() -> log.tem("WARNING", "sem destino válido"), 10);
		aquietar();
		assertThat(cerebro.chamadas()).isEmpty();
	}
}
