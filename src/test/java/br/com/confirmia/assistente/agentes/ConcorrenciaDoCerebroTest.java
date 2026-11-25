package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA10.20 (garantias 4 e 9): nenhuma falha desta spec muda o 200 {"ok": true}; dez conversas com a falsa segurando a resposta
 * são atendidas em paralelo; duas mensagens da mesma conversa são respondidas em ordem; todo sendText da resposta acontece com
 * o lock seguro. Casos de test_spec02_canal.py e test_concorrencia_lembretes.py.
 */
@Timeout(180)
class ConcorrenciaDoCerebroTest extends BaseDoCerebro {

	private List<String> jids(int de, int ate) {
		var l = new ArrayList<String>();
		for (int i = de; i < ate; i++) {
			l.add(jidN(i));
		}
		return l;
	}

	// port: test_10_conversas_simultaneas_nao_se_bloqueiam
	@RepeatedTest(3)
	void ca10_20_dez_conversas_com_a_falsa_segurando_a_resposta_sao_atendidas_em_paralelo() {
		var ids = new ArrayList<Long>();
		for (String jid : jids(60, 70)) {
			ids.add(conversaCom(jid, agenteTres(SONNET)));
		}
		var retencao = claude.segurar(p -> true);
		for (String jid : jids(60, 70)) {
			postar(msg(jid).texto("oi de " + jid));
		}
		assertThat(retencao.aguardarEntradas(10)).as("as dez estão na Anthropic ao mesmo tempo").isTrue();
		assertThat(claude.maximoSimultaneo()).isGreaterThanOrEqualTo(10);
		retencao.liberar();
		esperarEnvios(10);
		assentar();
		for (long id : ids) {
			assertThat(papeis(id)).containsExactly("user", "assistant");
		}
	}

	// port: test_mesma_conversa_em_serie_historico_alternado
	@RepeatedTest(3)
	void ca10_20_duas_mensagens_da_mesma_conversa_sao_respondidas_em_ordem_com_o_historico_alternado() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		var retencao = claude.segurar(p -> true);
		claude.roteiro(SONNET, Resposta.texto("resposta-1"), Resposta.texto("resposta-2"));
		postar(msg(CLIENTE).texto("primeira"));
		postar(msg(CLIENTE).texto("segunda"));
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		dormir(400);
		assertThat(retencao.entradas()).as("a segunda só começa depois de a primeira terminar").isEqualTo(1);
		retencao.liberar();
		esperarEnvios(2);
		assentar();
		assertThat(textosEnviados()).containsExactly("resposta-1", "resposta-2");
		assertThat(papeis(c)).containsExactly("user", "assistant", "user", "assistant");
		var p = claude.pedidos();
		assertThat(p).hasSize(2);
		assertThat(mensagensDe(p.get(1)).size()).isEqualTo(3);
		assertThat(mensagensDe(p.get(1)).get(1).get("content").asString()).isEqualTo("resposta-1");
	}

	@Test
	void ca10_20_dez_mensagens_seguidas_da_mesma_conversa_ficam_em_ordem_e_alternadas() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		for (int i = 0; i < 10; i++) {
			postar(msg(CLIENTE).texto("m" + i));
		}
		esperarEnvios(10);
		assentar();
		var msgs = mensagens(c);
		assertThat(msgs).hasSize(20);
		for (int i = 0; i < 20; i++) {
			assertThat(msgs.get(i).get("papel")).isEqualTo(i % 2 == 0 ? "user" : "assistant");
		}
		for (int i = 0; i < 10; i++) {
			assertThat((String) msgs.get(2 * i).get("conteudo")).endsWith("m" + i);
		}
	}

	// port: test_mensagens_simultaneas_jids_diferentes_nao_se_misturam
	@Test
	void ca10_20_conversas_simultaneas_nao_misturam_o_historico() {
		for (String jid : jids(70, 80)) {
			conversaCom(jid, agenteTres(SONNET));
		}
		for (String jid : jids(70, 80)) {
			postar(msg(jid).texto("marca-" + jid));
		}
		esperarEnvios(10);
		assentar();
		for (var p : claude.pedidos()) {
			String corpo = p.texto();
			long marcas = jids(70, 80).stream().filter(j -> corpo.contains("marca-" + j)).count();
			assertThat(marcas).as("um pedido com mais de uma conversa").isEqualTo(1);
		}
	}

	@Test
	void ca10_20_todo_sendtext_da_resposta_acontece_com_o_lock_da_conversa_seguro() {
		for (String jid : jids(80, 85)) {
			conversaCom(jid, agenteTres(SONNET));
		}
		var sem = new CopyOnWriteArrayList<String>();
		evo.antesDeResponderSendText((pedido, id) -> {
			String jid = pedido.json().path("number").asString();
			if (!locks.ocupado(idPrincipal, jid)) {
				sem.add(jid);
			}
		});
		for (String jid : jids(80, 85)) {
			postar(msg(jid).texto("oi"));
		}
		esperarEnvios(5);
		assentar();
		assertThat(sem).as("sendText sem o lock da conversa").isEmpty();
	}

	@Test
	void ca10_20_o_envio_da_resposta_registra_o_id_antes_de_soltar_o_lock_e_o_eco_e_ignorado() {
		conversaCom(CLIENTE, agenteTres(SONNET));
		var ecoIgnorado = new java.util.concurrent.atomic.AtomicBoolean();
		evo.antesDeResponderSendText((pedido, id) -> {
			postar(msg(CLIENTE, id).deMim().texto("resposta do agente"));
			esperarAte(() -> eventosRegistrados(idPrincipal, id) == 1, 10);
			ecoIgnorado.set(true);
		});
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		assentar();
		assertThat(ecoIgnorado.get()).isTrue();
		assertThat(claude.pedidos()).hasSize(1);
		assertThat(envios()).hasSize(1);
		assertThat(enviadasRegistradas(idPrincipal)).hasSize(1);
	}

	@Test
	void ca10_20_nenhuma_falha_desta_spec_muda_o_200_ok_true() {
		long agente = agenteTres(SONNET);
		long c1 = conversaCom(CLIENTE, agente);
		conversaCom(TERCEIRO, agente);
		long s = servicoDoCerebro();
		conversaDeServico(HUMANO, s);
		// Anthropic 500 sem retentativa, ferramenta com erro, extração com erro, serviço fora, transcritor fora, uso sem tabela
		claude.roteiro(SONNET, Resposta.erro(500, "api_error").comCabecalho("x-should-retry", "false"));
		postar(msg(CLIENTE).texto("a"));
		esperarEnvios(1);
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "criar_lembrete", entrada()), Resposta.texto("ok"));
		postar(msg(CLIENTE).texto("b"));
		esperarEnvios(2);
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.erro(400, "invalid_request_error"));
		for (int i = 0; i < 4; i++) {
			mensagem(c1, "user", "x" + i);
			mensagem(c1, "assistant", "y" + i);
		}
		postar(msg(CLIENTE).texto("c"));
		esperarEnvios(3);
		servico.derrubar();
		postar(msg(HUMANO).texto("d"));
		transcritor.responder(500, "x");
		evo.midia("a".getBytes());
		postar(msg(TERCEIRO).audio(5));
		esperarEnvios(4);
		PostgresDeTeste.tirarTabela("uso");
		postar(msg(TERCEIRO).texto("e"));
		esperarEnvios(5);
		aquietar();
		assentar();
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca10_20_webhook_com_token_errado_ou_vazio_e_recusado_e_nao_chama_a_anthropic() {
		conversaCom(CLIENTE, agenteTres(SONNET));
		String corpo = msg(CLIENTE).texto("oi").json();
		for (String caminho : new String[]{"/webhook/evolution/" + principal() + "/token-errado", "/webhook/evolution/" + principal() + "/",
				"/webhook/evolution/" + principal() + "/" + tokenDoWebhook(principal()).toUpperCase()}) {
			var r = chamar(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(caminho)
					.contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(corpo));
			assertThat(status(r)).as(caminho).isIn(401, 403, 404);
		}
		dormir(300);
		assertThat(claude.pedidos()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(contar("mensagem", "")).isZero();
	}

	@Test
	void ca10_20_falha_do_cerebro_em_uma_conversa_nao_trava_as_outras() {
		long agente = agenteTres(SONNET);
		conversaCom(CLIENTE, agente);
		long outra = conversaCom(TERCEIRO, agente);
		claude.regra(p -> p.texto().contains("falha-aqui") ? Resposta.erro(400, "invalid_request_error") : null);
		postar(msg(CLIENTE).texto("falha-aqui"));
		postar(msg(TERCEIRO).texto("normal"));
		esperarEnvios(2);
		assentar();
		assertThat(textosEnviados()).containsExactlyInAnyOrder(PROBLEMA, "resposta do agente");
		assertThat(papeis(outra)).containsExactly("user", "assistant");
	}
}
