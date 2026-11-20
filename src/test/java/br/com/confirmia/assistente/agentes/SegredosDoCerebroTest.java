package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.nucleo.TesteBase;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA10.17 (D14, garantia 5): os valores sintéticos únicos (ANTHROPIC_API_KEY, JWT_SECRET, WEBHOOK_SECRET, EVOLUTION_KEY, o token
 * do webhook, os cabeçalhos e a URL do serviço) nunca aparecem em corpo de pedido à Anthropic, em corpo enviado à Evolution ou
 * ao serviço, nem em linha de log, inclusive nos erros. A chave só vale no cabeçalho x-api-key. O BaseDoCerebro repete esta
 * conferência no AfterEach de todo teste da spec; aqui estão os cenários feitos para vazar.
 */
@Timeout(120)
class SegredosDoCerebroTest extends BaseDoCerebro {

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
	}

	private void nenhumSegredoSoltoNoLogNemNosCorpos() {
		for (String segredo : new String[] { AnthropicFalsa.CHAVE, TesteBase.SEGREDO, SEGREDO_DO_WEBHOOK, EvolutionFalsa.CHAVE,
				tokenDoWebhook(principal()), "segredo-do-servico-3b7e1c" }) {
			assertThat(log.tudo()).as("log").doesNotContain(segredo);
			claude.pedidos().forEach(p -> assertThat(p.texto()).as("corpo à Anthropic").doesNotContain(segredo));
			evo.pedidos().forEach(p -> assertThat(p.corpo() == null ? "" : p.corpo()).as("corpo à Evolution").doesNotContain(segredo));
			servico.pedidos().forEach(p -> assertThat(p.texto()).as("corpo ao serviço").doesNotContain(segredo));
		}
	}

	@Test
	void ca10_17_a_chave_da_anthropic_so_aparece_no_cabecalho_x_api_key() {
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "listar_lembretes", entrada()), Resposta.texto("ok"));
		falar(CLIENTE, "oi");
		assertThat(claude.pedidos()).hasSize(2);
		for (var p : claude.pedidos()) {
			assertThat(p.header("x-api-key")).isEqualTo(AnthropicFalsa.CHAVE);
			p.headers().forEach((k, v) -> {
				if (!k.equals("x-api-key")) {
					assertThat(v).as("cabeçalho " + k).doesNotContain(AnthropicFalsa.CHAVE);
				}
			});
			assertThat(p.texto()).doesNotContain(AnthropicFalsa.CHAVE);
		}
		nenhumSegredoSoltoNoLogNemNosCorpos();
	}

	@Test
	void ca10_17_erro_401_com_a_chave_ecoada_no_corpo_da_resposta_nao_vai_ao_log() {
		claude.roteiro(SONNET, Resposta.corpoCru(401, "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":"
				+ "\"invalid x-api-key: " + AnthropicFalsa.CHAVE + " corpo-ecoado-8812\"}}"));
		falar(CLIENTE, "oi");
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).isTrue();
		assertThat(log.tudo()).doesNotContain("corpo-ecoado-8812").doesNotContain(AnthropicFalsa.CHAVE);
		nenhumSegredoSoltoNoLogNemNosCorpos();
	}

	@Test
	void ca10_17_erro_5xx_com_retentativas_nao_loga_nem_corpo_nem_cabecalho() {
		claude.roteiro(SONNET, Resposta.erro(500, "api_error"), Resposta.erro(500, "api_error"), Resposta.erro(500, "api_error"));
		falar(CLIENTE, "mensagem-privada-5531");
		assertThat(log.tudo()).doesNotContain("mensagem-privada-5531").doesNotContain("x-api-key");
		nenhumSegredoSoltoNoLogNemNosCorpos();
	}

	@Test
	void ca10_17_o_texto_das_mensagens_nao_vai_para_o_log_em_nenhum_caminho() {
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "listar_lembretes", entrada()), Resposta.texto("resposta-privada-7741"));
		falar(CLIENTE, "pergunta-privada-7741");
		claude.roteiro(SONNET, Resposta.erro(400, "invalid_request_error"));
		falar(CLIENTE, "pergunta-privada-7742");
		assertThat(log.tudo()).doesNotContain("-privada-7741").doesNotContain("pergunta-privada-7742");
	}

	@Test
	void ca10_17_servico_com_falha_nao_loga_a_url_os_cabecalhos_nem_o_corpo() {
		long s = servicoEm(servico.hook() + "?token=token-na-url-77", "{\"Authorization\":\"" + ServicoDoCerebro.SEGREDO_DO_CABECALHO + "\"}", 1);
		long c = conversaDeServico(TERCEIRO, s);
		servico.responder(500, "{\"reply\":\"corpo-do-servico-6612\",\"segredo\":\"" + ServicoDoCerebro.SEGREDO_DO_CABECALHO + "\"}");
		postar(msg(TERCEIRO).texto("pedido-privado-9931"));
		esperarAte(() -> servico.pedidos().size() >= 1, 15);
		aquietar();
		assentar();
		assertThat(log.tudo()).doesNotContain("token-na-url-77").doesNotContain("corpo-do-servico-6612").doesNotContain("pedido-privado-9931")
			.doesNotContain("segredo-do-servico-3b7e1c");
		assertThat(c).isPositive();
		nenhumSegredoSoltoNoLogNemNosCorpos();
	}

	@Test
	void ca10_17_servico_recusado_pela_rede_segura_loga_so_o_motivo() {
		long s = servicoEm(servico.hook() + "?token=token-na-url-88", "{\"Authorization\":\"" + ServicoDoCerebro.SEGREDO_DO_CABECALHO + "\"}", 0);
		conversaDeServico(TERCEIRO, s);
		postar(msg(TERCEIRO).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "recusado para " + TERCEIRO + ": rede_interna"), 15);
		aquietar();
		assertThat(log.tudo()).doesNotContain("token-na-url-88").doesNotContain("segredo-do-servico-3b7e1c").doesNotContain(servico.base());
	}

	@Test
	void ca10_17_corpo_da_evolution_so_leva_o_texto_da_resposta() {
		falar(CLIENTE, "oi");
		for (var p : evo.chamadas("sendtext")) {
			assertThat(p.corpo()).doesNotContain(AnthropicFalsa.CHAVE).doesNotContain(TesteBase.SEGREDO).doesNotContain(SEGREDO_DO_WEBHOOK);
		}
	}

	@Test
	void ca10_17_o_system_e_as_mensagens_nao_levam_variavel_de_ambiente() {
		falar(CLIENTE, "oi");
		String corpo = claude.pedidos().getFirst().texto();
		for (var e : System.getenv().entrySet()) {
			String v = e.getValue();
			if (v != null && v.length() >= 16 && (e.getKey().contains("SECRET") || e.getKey().contains("KEY") || e.getKey().contains("PASSWORD")
					|| e.getKey().contains("TOKEN"))) {
				assertThat(corpo).as("variável " + e.getKey()).doesNotContain(v);
			}
		}
		assertThat(conversa).isPositive();
	}

	@Test
	void ca10_17_o_token_do_webhook_nao_aparece_nem_quando_o_agente_falha_no_meio() {
		claude.roteiro(SONNET, Resposta.silencio(), Resposta.silencio(), Resposta.silencio());
		falar(CLIENTE, "oi");
		assertThat(log.tudo()).doesNotContain(tokenDoWebhook(principal()));
		nenhumSegredoSoltoNoLogNemNosCorpos();
	}
}
