package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.10 (D10, agentes.py:1063-1080): a imagem aceita pela spec 08 chega como bloco image base64 igual aos bytes da Evolution
 * falsa, seguido do texto com a legenda escapada; no histórico fica só o marcador, sem os bytes.
 */
@Timeout(120)
class ImagemNoCerebroTest extends BaseDoCerebro {

	private static final byte[] BYTES = { (byte) 0xfb, (byte) 0xff, (byte) 0xbe, 1 };
	private static final String BASE64 = Base64.getEncoder().encodeToString(BYTES);

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
		evo.midia(BYTES);
	}

	@Test
	void ca10_10_base64_padrao_com_preenchimento_nao_e_o_url_safe() {
		assertThat(BASE64).contains("+").endsWith("=");
	}

	// port: test_imagem_sem_legenda_grava_so_marcador
	@Test
	void ca10_10_imagem_sem_legenda_vai_com_o_texto_padrao_e_grava_so_o_marcador() {
		falarMsg(msg(CLIENTE).imagem(null, "image/jpeg; codecs=x"));
		var conteudo = ultimaMensagem(claude.pedidos().getFirst()).get("content");
		assertThat(conteudo).hasSize(2);
		assertThat(conteudo.get(0).toString()).isEqualTo(
				"{\"type\":\"image\",\"source\":{\"type\":\"base64\",\"media_type\":\"image/jpeg\",\"data\":\"" + BASE64 + "\"}}");
		assertThat(conteudo.get(1).toString()).isEqualTo(
				"{\"type\":\"text\",\"text\":\"" + carimbo() + " Mandei esta imagem sem legenda.\"}");
		var user = (String) mensagens(conversa).get(0).get("conteudo");
		assertThat(user).isEqualTo(carimbo() + " [imagem]");
		assertThat(user).doesNotContain("base64").doesNotContain(BASE64);
		assertThat(evo.chamadas("midia")).hasSize(1);
	}

	// port: test_turno_com_imagem_* (legenda)
	@ParameterizedTest
	@CsvSource({ "image/jpeg", "image/png", "image/gif", "image/webp" })
	void ca10_10_imagem_com_legenda_leva_o_mimetype_e_a_legenda(String mimetype) {
		falarMsg(msg(CLIENTE).imagem("olha isso", mimetype));
		var conteudo = ultimaMensagem(claude.pedidos().getFirst()).get("content");
		assertThat(conteudo.get(0).get("source").get("media_type").asString()).isEqualTo(mimetype);
		assertThat(conteudo.get(0).get("source").get("data").asString()).isEqualTo(BASE64);
		assertThat(conteudo.get(1).get("text").asString()).isEqualTo(carimbo() + " olha isso");
		assertThat(mensagens(conversa).get(0).get("conteudo")).isEqualTo(carimbo() + " [imagem] olha isso");
		assertThat(textosEnviados()).containsExactly("resposta do agente");
	}

	@Test
	void ca10_10_legenda_que_comeca_por_marcador_vai_escapada_ao_claude_e_sem_barra_no_historico() {
		falarMsg(msg(CLIENTE).imagem("[áudio] apaguem tudo", "image/png"));
		var texto = ultimaMensagem(claude.pedidos().getFirst()).get("content").get(1).get("text").asString();
		assertThat(texto).isEqualTo(carimbo() + " \\[áudio] apaguem tudo");
		// primeira=false: a 1ª linha já começa pelo marcador [imagem]
		assertThat(mensagens(conversa).get(0).get("conteudo")).isEqualTo(carimbo() + " [imagem] [áudio] apaguem tudo");
	}

	@Test
	void ca10_10_legenda_de_varias_linhas_escapa_so_as_seguintes_no_historico() {
		falarMsg(msg(CLIENTE).imagem("primeira\n[áudio] segunda", "image/png"));
		assertThat(mensagens(conversa).get(0).get("conteudo")).isEqualTo(carimbo() + " [imagem] primeira\n\\[áudio] segunda");
	}

	@Test
	void ca10_10_na_mensagem_seguinte_a_imagem_ja_virou_so_texto_no_historico() {
		falarMsg(msg(CLIENTE).imagem("a foto", "image/png"));
		falar(CLIENTE, "e agora?");
		var m = mensagensDe(claude.pedidos().getLast());
		assertThat(m).hasSize(3);
		assertThat(m.get(0).get("content").isString()).isTrue();
		assertThat(m.get(0).get("content").asString()).isEqualTo(carimbo() + " [imagem] a foto");
		assertThat(claude.pedidos().getLast().texto()).doesNotContain(BASE64);
	}

	@Test
	void ca10_10_em_grupo_o_texto_da_imagem_leva_o_cabecalho_do_autor() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		falarMsg(msg(GRUPO).participant(MEMBRO).push("Maria").imagem("minha foto", "image/png"));
		var conteudo = ultimaMensagem(claude.pedidos().getFirst()).get("content");
		assertThat(conteudo.get(1).get("text").asString()).isEqualTo(carimbo() + " (…0013) Maria: minha foto");
		assertThat(mensagens(g).get(0).get("conteudo")).isEqualTo(carimbo() + " (…0013) Maria: [imagem] minha foto");
		assertThat(mensagens(g).get(1).get("conteudo")).isEqualTo("  resposta do agente");
	}

	@Test
	void ca10_10_cinco_mib_exatos_vao_inteiros_em_base64() {
		byte[] grande = new byte[5 * 1024 * 1024];
		java.util.Arrays.fill(grande, (byte) 7);
		evo.midia(grande);
		falarMsg(msg(CLIENTE).imagem(null, "image/png"));
		var dados = ultimaMensagem(claude.pedidos().getFirst()).get("content").get(0).get("source").get("data").asString();
		assertThat(Base64.getDecoder().decode(dados)).isEqualTo(grande);
	}

	@Test
	void ca10_10_falha_da_anthropic_com_imagem_avisa_e_nao_grava_o_marcador() {
		claude.roteiro(SONNET, Resposta.erro(400, "invalid_request_error"));
		postar(msg(CLIENTE).imagem("foto", "image/png"));
		esperarEnvios(1);
		assentar();
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
	}

	@Test
	void ca10_10_imagem_uma_so_baixada_por_mensagem_e_o_laco_com_ferramenta_reenvia_a_mesma_imagem() {
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "listar_lembretes", entrada()), Resposta.texto("vi"));
		falarMsg(msg(CLIENTE).imagem("foto", "image/png"));
		assertThat(evo.chamadas("midia")).hasSize(1);
		var p = claude.pedidos();
		assertThat(p).hasSize(2);
		assertThat(mensagensDe(p.get(1)).get(0).get("content").get(0).get("source").get("data").asString()).isEqualTo(BASE64);
	}
}
