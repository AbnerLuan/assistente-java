package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * CA03.4: o evento. Ausente vale mensagem; MESSAGES_UPSERT e messages.upsert são o mesmo; vazio ou não texto é
 * ignorado com WARNING; evento desconhecido é ignorado. Mais os payloads sem data/key da CA03.2 (PESSOAL).
 * Fonte: roteamento.py:_evento e 345-360; tests/webhook/test_spec02_canal.py.
 */
@ExtendWith(OutputCaptureExtension.class)
class EventosDoWebhookTest extends BaseDoReceptor {

	private int seq;

	private Map<String, Object> mensagemComEvento(Object evento, boolean ausente) {
		var corpo = payload(JID, "EV" + (++seq), "oi");
		if (ausente) {
			corpo.remove("event");
		}
		else {
			corpo.put("event", evento);
		}
		return corpo;
	}

	@Test
	void ca03_4_as_formas_de_messages_upsert_sao_o_mesmo_evento_e_event_ausente_vale_mensagem() {
		// port: test_webhook_formas_aceitas_de_messages_upsert
		semearConversa(numeroId, JID);
		postarMensagem(principal(), mensagemComEvento("messages.upsert", false));
		postarMensagem(principal(), mensagemComEvento("MESSAGES_UPSERT", false));
		postarMensagem(principal(), mensagemComEvento("Messages.Upsert", false));
		postarMensagem(principal(), mensagemComEvento(null, true));
		assertThat(aguardar(() -> tratador.recebidas.size() == 4, 5000)).as("as 4 formas").isTrue();
		assertThat(contar("webhook_evento")).isEqualTo(4);
		assertThat(atendimento.recebidas).isEmpty();
	}

	@Test
	void ca03_4_event_presente_nulo_ou_vazio_e_ignorado_com_warning_e_sem_dedupe(CapturedOutput saida) {
		// port: test_v1_event_presente_null_ou_vazio_ignorado e test_v1_event_null_nao_e_o_mesmo_que_sem_event
		semearConversa(numeroId, JID);
		for (String evento : new String[] { null, "" }) {
			int antes = saida.getAll().length();
			var r = postarMensagem(principal(), mensagemComEvento(evento, false));
			assertThat(ok(r, true)).isTrue();
			final int desde = antes;
			Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
					saida.getAll().substring(desde)).as("WARNING para event=" + evento).containsIgnoringCase("WARN"));
		}
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
		// controle: o mesmo corpo SEM a chave event é processado
		postarMensagem(principal(), mensagemComEvento(null, true));
		assertThat(aguardar(() -> tratador.recebidas.size() == 1, 5000)).isTrue();
	}

	@Test
	void ca03_4_event_em_branco_ou_so_espacos_nao_vira_mensagem() {
		semearConversa(numeroId, JID);
		assertThat(ok(postarMensagem(principal(), mensagemComEvento("   ", false)), true)).isTrue();
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
		postarMensagem(principal(), mensagemComEvento(null, true)); // controle: sem event é mensagem
		assertThat(aguardar(() -> tratador.recebidas.size() == 1, 5000)).isTrue();
	}

	@Test
	void ca03_4_event_que_nao_e_texto_e_ignorado_com_warning(CapturedOutput saida) {
		// port: test_webhook_evento_com_tipo_errado_nao_vira_mensagem
		semearConversa(numeroId, JID);
		for (Object evento : new Object[] { 123, List.of("messages.upsert"), Map.of("x", 1), 1.5, false }) {
			int antes = saida.getAll().length();
			var r = postarMensagem(principal(), mensagemComEvento(evento, false));
			assertThat(ok(r, true)).as("event=" + evento).isTrue();
			final int desde = antes;
			Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
					saida.getAll().substring(desde)).as("WARNING para event=" + evento).containsIgnoringCase("WARN"));
		}
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
		assertThat(contar("conversa")).isEqualTo(1);
	}

	@Test
	void ca03_4_evento_desconhecido_e_ignorado_sem_dedupe_sem_pendente_e_sem_mexer_no_numero() {
		// port: test_webhook_evento_desconhecido_ignorado
		semearConversa(numeroId, JID);
		List<String> eventos = new ArrayList<>(List.of("presence.update", "messages.update", "MESSAGES_UPDATE",
				"qrcode.updated", "QRCODE_UPDATED", "send.message", "messages.delete", "chats.upsert",
				"contacts.update", "groups.upsert", "x".repeat(10_000), "messages.upsert.extra", "messages upsert",
				"messages-upsert", "messagesupsert", "messages.upsert\n"));
		for (String evento : eventos) {
			var r = postarMensagem(principal(), mensagemComEvento(evento, false));
			assertThat(ok(r, true)).as("event=" + evento.substring(0, Math.min(30, evento.length()))).isTrue();
		}
		nadaProcessado();
		assertThat(contar("webhook_evento")).isZero();
		assertThat(contar("conversa")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT status FROM numero WHERE id = ?").param(numeroId).query(String.class).single())
			.isEqualTo("desconhecido");
	}

	@Test
	void ca03_4_evento_desconhecido_de_jid_novo_nao_cria_pendente() {
		for (String evento : List.of("presence.update", "messages.update", "qrcode.updated")) {
			assertThat(ok(postarMensagem(principal(), mensagemComEvento(evento, false)), true)).isTrue();
		}
		nadaProcessado();
		assertThat(contar("conversa")).isZero();
		assertThat(contar("webhook_evento")).isZero();
		postarMensagem(principal(), mensagemComEvento(null, true)); // controle: o jid novo, com mensagem, vira pendente
		assertThat(aguardar(() -> contar("conversa") == 1, 5000)).isTrue();
	}

	@Test
	void ca03_4_evento_desconhecido_loga_no_maximo_debug_e_nao_vira_warning(CapturedOutput saida) {
		// a spec 07 revogou a D5: qrcode.updated sem QR agora da WARNING (numeros.py:201); usa-se um evento realmente desconhecido
		assertThat(ok(postarMensagem(principal(), mensagemComEvento("evento.que.nao.existe", false)), true)).isTrue();
		assentar();
		assertThat(saida.getAll()).doesNotContain("WARN");
	}

	@Test
	void ca03_4_payloads_sem_data_ou_key_dao_200_e_nao_chegam_ao_tratador() {
		// port: test_webhook_payload_sem_data_ou_key_200_sem_resposta (os que não chegam ao tratamento)
		semearConversa(numeroId, JID);
		var m = new java.util.LinkedHashMap<String, Object>();
		List<Map<String, Object>> corpos = new ArrayList<>();
		corpos.add(Map.of("event", "messages.upsert"));
		for (Object data : new Object[] { List.of(), 42, "x", Map.of() }) {
			corpos.add(Map.of("event", "messages.upsert", "data", data));
		}
		m.put("event", "messages.upsert");
		m.put("data", java.util.Collections.singletonMap("key", null));
		corpos.add(m);
		for (Object key : new Object[] { List.of(), 7, "abc" }) {
			corpos.add(Map.of("event", "messages.upsert", "data", Map.of("key", key)));
		}
		var nulo = new java.util.LinkedHashMap<String, Object>();
		nulo.put("event", "messages.upsert");
		nulo.put("data", null);
		corpos.add(nulo);
		corpos.add(Map.of("event", "messages.upsert", "data",
				Map.of("key", java.util.Collections.singletonMap("remoteJid", null))));
		corpos.add(Map.of("event", "messages.upsert", "data", Map.of("key", Map.of("remoteJid", List.of("x"), "id", "K5"))));
		corpos.add(Map.of("event", "messages.upsert", "data", Map.of("key", Map.of("remoteJid", 5511, "id", "K6"))));
		for (var corpo : corpos) {
			assertThat(ok(postarMensagem(principal(), corpo), true)).as(json(corpo)).isTrue();
		}
		nadaProcessado();
		assertThat(contar("conversa")).isEqualTo(1);
	}

	@Test
	void ca03_4_evento_de_mensagem_chega_ao_tratador_uma_vez_por_key_id() {
		semearConversa(numeroId, JID);
		postarMensagem(principal(), payload(JID, "UNICA", "oi"));
		assertThat(aguardar(() -> tratador.recebidas.size() == 1, 5000)).isTrue();
		assertThat(tratador.recebidas.get(0).waMsgId()).isEqualTo("UNICA");
	}
}
