package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * F1c (decisão B): o NUL de qualquer texto do evento do WhatsApp é removido num ponto só antes de gravar, e o webhook segue 200. Além da
 * conversation (TurnoEGravacaoTest), cobre a mensagem estendida e a legenda de imagem.
 */
@Timeout(120)
class NulNoWhatsappTest extends BaseDoCerebro {

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
		evo.midia(Base64.getDecoder().decode("+/++AQ=="));
	}

	@ParameterizedTest
	@ValueSource(strings = {"nul\u0000no meio", "\u0000no inicio", "no fim\u0000"})
	void nul_no_texto_estendido_e_removido_antes_de_gravar(String texto) {
		String limpo = texto.replace("\u0000", "");
		falarMsg(msg(CLIENTE).estendida(texto));
		var msgs = mensagens(conversa);
		assertThat(msgs).hasSize(2);
		assertThat((String) msgs.get(0).get("conteudo")).endsWith(limpo.strip()).doesNotContain("\u0000");
		assertThat(ultimaMensagem(claude.pedidos().getFirst()).get("content").asString()).endsWith(limpo.strip()).doesNotContain("\u0000");
	}

	@ParameterizedTest
	@ValueSource(strings = {"nul\u0000na legenda", "\u0000legenda", "legenda\u0000"})
	void nul_na_legenda_da_imagem_e_removido_antes_de_gravar(String legenda) {
		String limpa = legenda.replace("\u0000", "");
		falarMsg(msg(CLIENTE).imagem(legenda, "image/jpeg"));
		var msgs = mensagens(conversa);
		assertThat(msgs).hasSize(2);
		assertThat((String) msgs.get(0).get("conteudo")).endsWith("[imagem] " + limpa).doesNotContain("\u0000");
		assertThat(claude.pedidos().getFirst().json().toString()).doesNotContain("\u0000");
	}
}
