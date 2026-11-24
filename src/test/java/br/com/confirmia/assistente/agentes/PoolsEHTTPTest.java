package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.context.annotation.Import;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.base.teste.ConfigDoResolvedor;
import br.com.confirmia.assistente.ia.ClienteAnthropic;

/**
 * CA10.20, CA10.15, CA10.8 (revisor): os pools de conexão são grandes como o do SDK (max_connections=1000) e o cliente de um
 * cliente por chamada do Python; a conexão recusada repete 3 vezes; os corpos de resposta têm teto (Anthropic 32 MiB, transcritor
 * 1 MiB), e acima dele é falha da chamada.
 */
@Import(ConfigDoResolvedor.class)
@Timeout(180)
class PoolsEHTTPTest extends BaseDoCerebro {

	@Test
	void ca10_20_trinta_chamadas_simultaneas_a_anthropic_estao_todas_dentro_ao_mesmo_tempo() {
		for (int i = 60; i < 90; i++) {
			conversaCom(jidN(i), agenteTres(SONNET));
		}
		var retencao = claude.segurar(p -> true);
		for (int i = 60; i < 90; i++) {
			postar(msg(jidN(i)).texto("oi"));
		}
		assertThat(retencao.aguardarEntradas(30)).as("as trinta na Anthropic ao mesmo tempo (pool de 1000, não de 5 por rota)").isTrue();
		assertThat(claude.maximoSimultaneo()).isGreaterThanOrEqualTo(30);
		retencao.liberar();
		esperarEnvios(30);
		assentar();
	}

	@Test
	void ca10_15_oito_conversas_para_o_mesmo_servico_lento_recebem_todas_o_reply() {
		long s = servicoDoCerebro();
		var jids = new ArrayList<String>();
		for (int i = 70; i < 78; i++) {
			conversaDeServico(jidN(i), s);
			jids.add(jidN(i));
		}
		servico.segurar();
		servico.responder(200, "{\"reply\":\"ok\"}");
		for (String jid : jids) {
			postar(msg(jid).texto("de " + jid));
		}
		assertThat(servico.aguardarEntrada(8)).as("as oito dentro do serviço ao mesmo tempo").isTrue();
		servico.liberar();
		esperarEnvios(8);
		assentar();
		assertThat(textosEnviados()).hasSize(8).containsOnly("ok");
	}

	@Test
	void ca10_8_corpo_da_anthropic_acima_de_32_mib_e_falha_de_rede_com_3_tentativas_sem_corpo_no_log() {
		long conversa = conversaCom(CLIENTE, agenteTres(SONNET));
		String grande = "{\"x\":\"" + "z".repeat(ClienteAnthropic.TETO_DO_CORPO + 10) + "\"}";
		claude.roteiro(SONNET, Resposta.corpoCru(200, grande), Resposta.corpoCru(200, grande), Resposta.corpoCru(200, grande));
		falar(CLIENTE, "oi");
		assertThat(claude.pedidos()).hasSize(3);
		assertThat(espera.esperas()).hasSize(2);
		assertThat(textosEnviados()).containsExactly(PROBLEMA);
		assertThat(mensagens(conversa)).isEmpty();
		assertThat(log.tem("ERROR", "Falha ao chamar a API da Anthropic")).isTrue();
		assertThat(log.tudo()).doesNotContain("zzzzzzzzzz");
	}

	@Test
	void ca10_16_corpo_do_transcritor_acima_de_1_mib_e_a_falha_que_ja_existe() {
		conversaCom(CLIENTE, agenteTres(SONNET));
		transcritor.responder(200, "{\"texto\":\"" + "t".repeat(1024 * 1024 + 10) + "\"}");
		audioQueFalha();
	}
}
