package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA10.16 (D12, whatsapp.py:130-158): o áudio válido da spec 08 é baixado uma vez, vai em POST /transcrever (octet-stream) ao
 * transcritor falso e o texto devolvido segue ao Claude como "[carimbo] [áudio] <transcrição escapada>". Falhas dão a resposta
 * e o ERROR da spec 08. Fora do ar e sem URL: TranscricaoForaDoArTest e TranscricaoSemUrlTest.
 */
@Timeout(120)
class TranscricaoTest extends BaseDoCerebro {

	private static final byte[] AUDIO = { 0x4f, 0x67, 0x67, 0x53, 0x00, (byte) 0xff, (byte) 0x80, 1, 2, 3 };

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
		evo.midia(AUDIO);
	}

	// port: test_audio_transcrito_vai_para_claude
	@Test
	void ca10_16_o_audio_e_baixado_uma_vez_enviado_em_post_transcrever_e_o_texto_vai_ao_claude() {
		transcritor.devolver("me lembra de comprar pão");
		falarMsg(msg(CLIENTE).audio(5));
		assertThat(evo.chamadas("midia")).hasSize(1);
		var t = transcritor.pedidos();
		assertThat(t).hasSize(1);
		assertThat(t.getFirst().metodo()).isEqualTo("POST");
		assertThat(t.getFirst().caminho()).isEqualTo("/transcrever");
		assertThat(t.getFirst().corpo()).isEqualTo(AUDIO);
		assertThat(t.getFirst().header("content-type")).startsWith("application/octet-stream");
		assertThat(ultimaMensagem(claude.pedidos().getFirst()).get("content").asString())
			.isEqualTo(carimbo() + " [áudio] me lembra de comprar pão");
		assertThat(mensagens(conversa).get(0).get("conteudo")).isEqualTo(carimbo() + " [áudio] me lembra de comprar pão");
		assertThat(textosEnviados()).containsExactly("resposta do agente");
	}

	@Test
	void ca10_16_a_transcricao_que_comeca_por_marcador_ou_tem_linhas_de_sinal_e_escapada_com_primeira_false() {
		transcritor.devolver("[imagem] contrato\n(a) item\ncomum");
		falarMsg(msg(CLIENTE).audio(5));
		assertThat(ultimaMensagem(claude.pedidos().getFirst()).get("content").asString())
			.isEqualTo(carimbo() + " [áudio] [imagem] contrato\n\\(a) item\ncomum");
	}

	@Test
	void ca10_16_em_grupo_a_transcricao_vai_recuada_com_o_cabecalho_do_autor() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		transcritor.devolver("linha um\nlinha dois");
		falarMsg(msg(GRUPO).participant(MEMBRO).audio(5));
		assertThat(ultimaMensagem(claude.pedidos().getFirst()).get("content").asString())
			.isEqualTo(carimbo() + " (…0013) Fulano: [áudio] linha um\n  linha dois");
		assertThat(mensagens(g).get(0).get("conteudo")).isEqualTo(carimbo() + " (…0013) Fulano: [áudio] linha um\n  linha dois");
	}

	@Test
	void ca10_16_unicode_e_texto_grande_na_transcricao() {
		String texto = "ação 日本語 😀 " + "palavra ".repeat(5000);
		transcritor.devolver(texto);
		falarMsg(msg(CLIENTE).audio(5));
		assertThat(ultimaMensagem(claude.pedidos().getFirst()).get("content").asString()).startsWith(carimbo() + " [áudio] ação 日本語 😀 palavra");
	}

	@Test
	void ca10_16_a_transcricao_tambem_pode_pedir_ferramenta_e_o_laco_segue() {
		transcritor.devolver("me lembra do pão");
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "listar_lembretes", entrada()),
				AnthropicFalsa.Resposta.texto("anotado"));
		falarMsg(msg(CLIENTE).audio(5));
		assertThat(claude.pedidos()).hasSize(2);
		assertThat(textosEnviados()).containsExactly("anotado");
	}

	// port: test_audio_transcricao_vazia
	@Test
	void ca10_16_transcricao_vazia_responde_nao_entendi_sem_error_e_sem_claude() {
		transcritor.devolver("");
		postar(msg(CLIENTE).audio(5));
		esperarEnvios(1);
		assentar();
		assertThat(textosEnviados()).containsExactly(NAO_ENTENDI);
		assertThat(claude.pedidos()).isEmpty();
		assertThat(contar("mensagem", "")).isZero();
		assertThat(log.tem("ERROR", "Falha ao baixar ou transcrever")).isFalse();
	}

	// port: test_audio_falha_na_transcricao
	@Test
	void ca10_16_transcritor_com_500_da_a_resposta_e_o_error() {
		transcritor.responder(500, "{\"erro\":\"boom\"}");
		audioQueFalha();
		assertThat(transcritor.pedidos()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"outro\":\"x\"}", "{\"texto\":null}", "{\"texto\":123}", "{\"texto\":[\"a\"]}", "{\"texto\":{\"a\":1}}",
			"{\"texto\":true}", "[\"texto\"]", "\"texto\"", "null", "não é json", "", "{\"texto\":\"ok\"" })
	void ca10_16_resposta_sem_texto_textual_ou_json_invalido_da_a_resposta_e_o_error(String corpo) {
		transcritor.responder(200, corpo);
		audioQueFalha();
	}

	@ParameterizedTest
	@ValueSource(ints = { 302, 400, 404, 413, 502, 503 })
	void ca10_16_status_fora_de_2xx_da_a_resposta_e_o_error_e_nao_segue_redirect(int status) {
		transcritor.responder(status, "{\"texto\":\"nao pode valer\"}");
		audioQueFalha();
		assertThat(transcritor.pedidos()).hasSize(1);
	}

	@Test
	void ca10_16_transcritor_sem_resposta_estoura_o_prazo_configurado_e_solta_o_lock() {
		transcritor.silencio();
		long inicio = System.nanoTime();
		audioQueFalha();
		assertThat((System.nanoTime() - inicio) / 1e9).isLessThan(20.0);
		assertThat(transcritor.pedidos()).hasSize(1);
	}

	@Test
	void ca10_16_a_proxima_mensagem_e_tratada_depois_da_falha_do_transcritor() {
		transcritor.responder(500, "x");
		audioQueFalha();
		transcritor.devolver("voltou");
		falarMsg(msg(CLIENTE).audio(5));
		assertThat(ultimaMensagem(claude.pedidos().getFirst()).get("content").asString()).isEqualTo(carimbo() + " [áudio] voltou");
	}

	@Test
	void ca10_16_o_log_do_erro_nao_leva_o_texto_nem_o_corpo_da_resposta_do_transcritor() {
		transcritor.responder(500, "{\"texto\":\"conteudo-privado-do-audio-5521\"}");
		audioQueFalha();
		assertThat(log.tudo()).doesNotContain("conteudo-privado-do-audio-5521");
	}

	@Test
	void ca10_16_audio_de_conversa_desautorizada_nao_baixa_nem_transcreve() {
		conversa(idPrincipal, TERCEIRO, "individual", 0, "AGENTE", agenteTres(SONNET), 0, null);
		postar(msg(TERCEIRO).audio(5));
		aquietar();
		assertThat(evo.chamadas("midia")).isEmpty();
		assertThat(transcritor.pedidos()).isEmpty();
	}

	@Test
	void ca10_16_audio_longo_demais_nao_chega_ao_transcritor() {
		postar(msg(CLIENTE).audio(121));
		esperarEnvios(1);
		assentar();
		assertThat(transcritor.pedidos()).isEmpty();
		assertThat(evo.chamadas("midia")).isEmpty();
	}
}
