package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.8 (D2, agentes.py:1097-1100): erro, timeout e resposta inválida da Anthropic. Em todo caso o webhook responde 200, o
 * lock é solto, nada é gravado em mensagem, nenhuma linha nova em uso para a chamada que falhou e o aviso sai. Política de
 * retentativa do anthropic==1.8.0 (2 retentativas; x-should-retry; retry-after; backoff 0,5 x 2^n com jitter).
 */
@Timeout(120)
class ErroDaAnthropicTest extends BaseDoCerebro {

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
	}

	private void falharCom(Resposta... respostas) {
		claude.roteiro(SONNET, respostas);
		falar(CLIENTE, "oi");
	}

	private void resultadoDeFalha(int pedidos) {
		assertThat(claude.pedidos()).hasSize(pedidos);
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
		assertThat(usos(conversa)).isEmpty();
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).isTrue();
		assertThat(log.tudo()).doesNotContain(AnthropicFalsa.CORPO_DO_ERRO);
		assertThat(locks.quantos()).isZero();
	}

	private static Resposta erro(int status, String tipo, int vezes, Resposta[] saida, int de) {
		for (int i = 0; i < vezes; i++) {
			saida[de + i] = Resposta.erro(status, tipo);
		}
		return saida[de];
	}

	private static Resposta[] tres(int status, String tipo) {
		var r = new Resposta[3];
		erro(status, tipo, 3, r, 0);
		return r;
	}

	// port: test_claude_falhou_avisa_e_nao_grava
	@Test
	void ca10_8_400_invalid_request_error_1_pedido_sem_espera_e_log_com_tipo_e_status() {
		falharCom(Resposta.erro(400, "invalid_request_error"));
		resultadoDeFalha(1);
		assertThat(espera.esperas()).isEmpty();
		assertThat(log.tem("ERROR", "invalid_request_error")).isTrue();
		assertThat(log.linhas().stream().filter(l -> l.startsWith("ERROR Falha ao chamar a API da Anthropic"))
			.anyMatch(l -> l.contains("400"))).isTrue();
	}

	@ParameterizedTest
	@CsvSource({ "401,authentication_error", "403,permission_error", "404,not_found_error", "413,request_too_large",
			"422,invalid_request_error" })
	void ca10_8_4xx_sem_retentativa_1_pedido(int status, String tipo) {
		falharCom(Resposta.erro(status, tipo));
		resultadoDeFalha(1);
		assertThat(espera.esperas()).isEmpty();
	}

	@Test
	void ca10_8_401_o_log_nao_leva_a_chave() {
		falharCom(Resposta.erro(401, "authentication_error"));
		assertThat(log.tudo()).doesNotContain(AnthropicFalsa.CHAVE);
		resultadoDeFalha(1);
	}

	@Test
	void ca10_8_429_com_retry_after_2_da_3_pedidos_e_espera_2_s_duas_vezes() {
		var r = tres(429, "rate_limit_error");
		for (int i = 0; i < 3; i++) {
			r[i] = r[i].comCabecalho("retry-after", "2");
		}
		falharCom(r);
		resultadoDeFalha(3);
		assertThat(espera.esperas()).containsExactly(Duration.ofSeconds(2), Duration.ofSeconds(2));
	}

	@Test
	void ca10_8_retry_after_ms_vale_e_vence_o_retry_after() {
		var r = tres(429, "rate_limit_error");
		for (int i = 0; i < 3; i++) {
			r[i] = r[i].comCabecalho("retry-after-ms", "1500").comCabecalho("retry-after", "9");
		}
		falharCom(r);
		resultadoDeFalha(3);
		assertThat(espera.esperas()).containsExactly(Duration.ofMillis(1500), Duration.ofMillis(1500));
	}

	@ParameterizedTest
	@CsvSource({ "500,api_error", "529,overloaded_error", "502,api_error", "503,api_error", "408,timeout_error",
			"409,conflict_error" })
	void ca10_8_status_com_retentativa_da_3_pedidos_com_backoff_de_0_5_e_1_s_com_jitter(int status, String tipo) {
		falharCom(tres(status, tipo));
		resultadoDeFalha(3);
		var esperas = espera.esperas();
		assertThat(esperas).hasSize(2);
		assertThat(esperas.get(0)).isBetween(Duration.ofMillis(375), Duration.ofMillis(500));
		assertThat(esperas.get(1)).isBetween(Duration.ofMillis(750), Duration.ofMillis(1000));
	}

	@Test
	void ca10_8_as_tres_tentativas_mandam_o_mesmo_corpo() {
		falharCom(tres(500, "api_error"));
		var p = claude.pedidos();
		assertThat(p.get(1).texto()).isEqualTo(p.get(0).texto());
		assertThat(p.get(2).texto()).isEqualTo(p.get(0).texto());
	}

	@Test
	void ca10_8_500_com_x_should_retry_false_da_1_pedido() {
		falharCom(Resposta.erro(500, "api_error").comCabecalho("x-should-retry", "false"));
		resultadoDeFalha(1);
		assertThat(espera.esperas()).isEmpty();
	}

	@Test
	void ca10_8_429_com_x_should_retry_false_tambem_nao_repete() {
		falharCom(Resposta.erro(429, "rate_limit_error").comCabecalho("x-should-retry", "false").comCabecalho("retry-after", "1"));
		resultadoDeFalha(1);
	}

	@Test
	void ca10_8_400_com_x_should_retry_true_da_3_pedidos() {
		var r = new Resposta[3];
		for (int i = 0; i < 3; i++) {
			r[i] = Resposta.erro(400, "invalid_request_error").comCabecalho("x-should-retry", "true");
		}
		falharCom(r);
		resultadoDeFalha(3);
		assertThat(espera.esperas()).hasSize(2);
	}

	@Test
	void ca10_8_retry_after_zero_cai_no_backoff_e_o_enorme_vale_o_teto_de_60_s() {
		// Divergência do SDK por decisão do dono: o teto é 60 s (o SDK 1.8.0 usa 4.294.967 s); só 0 (ou ausente/ilegível) cai no backoff.
		var r = tres(429, "rate_limit_error");
		r[0] = r[0].comCabecalho("retry-after", "0");
		r[1] = r[1].comCabecalho("retry-after", "5000000");
		falharCom(r);
		resultadoDeFalha(3);
		var esperas = espera.esperas();
		assertThat(esperas.get(0)).isBetween(Duration.ofMillis(375), Duration.ofMillis(500));
		assertThat(esperas.get(1)).isEqualTo(Duration.ofSeconds(60));
	}

	@ParameterizedTest
	@CsvSource({ "59,59", "60,60", "61,60", "86400,60" })
	void ca10_8_retry_after_em_segundos_e_capado_em_60_s(String pedido, long esperado) {
		var r = tres(429, "rate_limit_error");
		r[0] = r[0].comCabecalho("retry-after", pedido);
		r[1] = r[1].comCabecalho("retry-after", pedido);
		falharCom(r);
		resultadoDeFalha(3);
		assertThat(espera.esperas()).containsExactly(Duration.ofSeconds(esperado), Duration.ofSeconds(esperado));
	}

	@ParameterizedTest
	@CsvSource({ "59000,59", "60000,60", "61000,60", "86400000,60" })
	void ca10_8_retry_after_ms_e_capado_em_60_s(String pedido, long esperado) {
		var r = tres(429, "rate_limit_error");
		r[0] = r[0].comCabecalho("retry-after-ms", pedido);
		r[1] = r[1].comCabecalho("retry-after-ms", pedido);
		falharCom(r);
		resultadoDeFalha(3);
		assertThat(espera.esperas()).containsExactly(Duration.ofSeconds(esperado), Duration.ofSeconds(esperado));
	}

	@Test
	void ca10_8_retry_after_data_http_daqui_a_1_hora_e_capado_em_60_s() {
		String data = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
			.format(relogio.instant().plusSeconds(3600).atZone(java.time.ZoneOffset.UTC));
		var r = tres(429, "rate_limit_error");
		r[0] = r[0].comCabecalho("retry-after", data);
		r[1] = r[1].comCabecalho("retry-after", data);
		falharCom(r);
		resultadoDeFalha(3);
		assertThat(espera.esperas()).containsExactly(Duration.ofSeconds(60), Duration.ofSeconds(60));
	}

	@Test
	void ca10_8_retry_after_lixo_cai_no_backoff_padrao() {
		var r = tres(500, "api_error");
		r[0] = r[0].comCabecalho("retry-after", "amanhã");
		r[1] = r[1].comCabecalho("retry-after", "-3");
		falharCom(r);
		resultadoDeFalha(3);
		assertThat(espera.esperas().get(0)).isBetween(Duration.ofMillis(375), Duration.ofMillis(500));
		assertThat(espera.esperas().get(1)).isBetween(Duration.ofMillis(750), Duration.ofMillis(1000));
	}

	@Test
	void ca10_8_silencio_alem_do_timeout_da_3_pedidos() {
		falharCom(Resposta.silencio(), Resposta.silencio(), Resposta.silencio());
		resultadoDeFalha(3);
	}

	@Test
	void ca10_8_conexao_derrubada_sem_resposta_da_3_pedidos() {
		falharCom(Resposta.derrubar(), Resposta.derrubar(), Resposta.derrubar());
		resultadoDeFalha(3);
	}

	@Test
	void ca10_8_500_seguido_de_200_responde_normalmente_com_uma_linha_em_uso() {
		falharCom(Resposta.erro(500, "api_error"), Resposta.texto("deu certo"));
		assertThat(claude.pedidos()).hasSize(2);
		assertThat(textosEnviados()).containsExactly("deu certo");
		assertThat(usos(conversa, "resposta")).hasSize(1);
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
		assertThat(espera.esperas()).hasSize(1);
	}

	@Test
	void ca10_8_silencio_seguido_de_200_responde_normalmente() {
		falharCom(Resposta.silencio(), Resposta.texto("voltou"));
		assertThat(textosEnviados()).containsExactly("voltou");
		assertThat(usos(conversa, "resposta")).hasSize(1);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "<html>bad gateway</html>", "''", "[]", "null", "{\"content\":\"x\"}", "{\"type\":\"error\"}" })
	void ca10_8_200_com_corpo_invalido_vira_o_aviso_e_nada_e_gravado(String corpo) {
		falharCom(Resposta.corpoCru(200, corpo.equals("''") ? "" : corpo));
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).isTrue();
		assertThat(usos(conversa, "resposta")).isEmpty();
	}

	@Test
	void ca10_8_erro_na_terceira_volta_deixa_as_duas_linhas_de_uso_e_o_efeito_das_ferramentas() {
		claude.roteiro(SONNET,
				Resposta.ferramenta("t1", "criar_lembrete", entrada("quando", futuro(90), "texto", "ficou")),
				Resposta.ferramenta("t2", "listar_lembretes", entrada()), Resposta.erro(400, "invalid_request_error"));
		falar(CLIENTE, "x");
		assertThat(claude.pedidos()).hasSize(3);
		assertThat(usos(conversa, "resposta")).hasSize(2);
		assertThat(lembretesPendentes(conversa)).containsExactly("ficou");
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
	}

	@Test
	void ca10_8_o_lock_e_solto_e_a_proxima_mensagem_da_conversa_e_tratada() {
		falharCom(Resposta.erro(400, "invalid_request_error"));
		claude.roteiro(SONNET, Resposta.texto("agora vai"));
		falar(CLIENTE, "de novo");
		assertThat(textosEnviados()).containsExactly(PROBLEMA, "agora vai");
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
		assertThat(locks.quantos()).isZero();
	}

	// port: test_digitando_cancelado_no_webhook_quando_claude_falha
	@Test
	void ca10_8_digitando_e_encerrado_quando_a_anthropic_falha() {
		falharCom(Resposta.erro(500, "api_error").comCabecalho("x-should-retry", "false"));
		long antes = evo.chamadas("presence").size();
		dormir(600);
		assertThat((long) evo.chamadas("presence").size()).isEqualTo(antes);
		assertThat(log.tem("ERROR", "digitando")).isFalse();
	}

	@Test
	void ca10_8_o_webhook_responde_200_ok_true_mesmo_com_a_anthropic_fora() {
		claude.roteiro(SONNET, Resposta.erro(500, "api_error").comCabecalho("x-should-retry", "false"));
		var r = postar(msg(CLIENTE).texto("oi")); // postar confere 200 {"ok": true}
		assertThat(status(r)).isEqualTo(200);
		esperarEnvios(1);
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
	}

	@Test
	void ca10_8_falha_da_anthropic_e_do_envio_do_aviso_nao_derruba_nada() {
		claude.roteiro(SONNET, Resposta.erro(500, "api_error").comCabecalho("x-should-retry", "false"));
		evo.falhar("sendtext", "500");
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> locks.quantos() == 0 && !claude.pedidos().isEmpty(), 15);
		assentar();
		assertThat(mensagens(conversa)).isEmpty();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca10_8_resposta_lenta_mas_dentro_do_timeout_nao_repete_e_funciona() {
		var retencao = claude.segurar(p -> true);
		claude.roteiro(SONNET, Resposta.texto("devagar"));
		postar(msg(CLIENTE).texto("oi"));
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		dormir(500);
		retencao.liberar();
		esperarEnvios(1);
		assentar();
		assertThat(claude.pedidos()).hasSize(1);
		assertThat(textosEnviados()).containsExactly("devagar");
		assertThat(espera.esperas()).isEmpty();
		assertThat(usos(conversa, "resposta")).hasSize(1);
	}

	@Test
	void ca10_8_dez_pedidos_com_falha_simultanea_de_conversas_diferentes_soltam_todos_os_locks() throws Exception {
		var jids = new ArrayList<String>();
		for (int i = 20; i < 30; i++) {
			String jid = jidN(i);
			jids.add(jid);
			conversaCom(jid, agenteTres(SONNET));
		}
		claude.regra(p -> Resposta.erro(400, "invalid_request_error"));
		for (String jid : jids) {
			postar(msg(jid).texto("oi"));
		}
		esperarEnvios(10);
		assentar();
		assertThat(envios().stream().map(Enviado::text).distinct().toList()).isEqualTo(List.of(PROBLEMA));
		assertThat(contar("mensagem", "")).isZero();
	}
}
