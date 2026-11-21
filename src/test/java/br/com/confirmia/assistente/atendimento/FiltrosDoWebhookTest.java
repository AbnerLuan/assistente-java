package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * CA12.3 (filtros antes do lock, roteamento.py:652-656 e :525-532) e a robustez do webhook (garantia 4: autenticado, sempre
 * 200 {"ok": true}, nunca derruba): grupo, tipos fora do módulo, payload malformado, jid inválido.
 */
@Timeout(180)
class FiltrosDoWebhookTest extends BaseDoAtendimento {

	private void nadaFoiGravado() {
		aquietarAtendimento();
		assertThat(totalDeConversas()).isZero();
		assertThat(contar("atendimento_conversa", "")).isZero();
		assertThat(contar("mensagem", "jid <> ?", "5500000000098" + SUFIXO)).isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_ca04_10_grupo_nao_cria_conversa
	@Test
	void ca12_3_mensagem_de_grupo_nao_grava_nada_nem_pendente_nem_conversa() {
		postar("atend-a", msg(GRUPO).participant(CLI).texto("oi grupo"));
		postar("atend-a", msg(GRUPO).deMim().texto("atendente no grupo"));
		postar("atend-a", msg(GRUPO).participant(CLI).estendida("@bot oi"));
		postar("atend-a", msg("5542999990000-1600000000@g.us").participant(CLI).texto("grupo antigo"));
		aquietarAtendimento();
		assertThat(contar("conversa", "tipo_jid = 'grupo'")).isZero();
		assertThat(totalDeConversas()).as("nem pendente").isZero();
		assertThat(contar("atendimento_conversa", "")).isZero();
		assertThat(contar("mensagem", "jid LIKE '%@g.us'")).isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_protocolo_reacao_e_tipos_desconhecidos_ignorados
	@ParameterizedTest
	@ValueSource(strings = { "protocolMessage", "reactionMessage", "pollCreationMessage", "editedMessage", "tipoQueNaoExiste", "" })
	void ca12_3_tipos_fora_do_modulo_gravam_nada_e_dao_200(String tipo) {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		for (boolean deMim : new boolean[] { false, true }) {
			Object corpo = tipo.isEmpty() ? "sem messageType" : Map.of("x", 1);
			var m = msg(CLI).cru(Map.of(tipo.isEmpty() ? "conversation" : tipo, corpo), tipo);
			postar("atend-a", deMim ? m.deMim() : m);
			postar("atend-a", deMim ? msg(CLI2).cru(Map.of("tipoQueNaoExiste", Map.of()), tipo).deMim()
					: msg(CLI2).cru(Map.of("tipoQueNaoExiste", Map.of()), tipo));
		}
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(eventos(c)).isEmpty();
		assertThat(conversaId(numA, CLI2)).as("e não cria conversa nova").isNull();
		assertThat(log.tem("DEBUG", "ignorada no atendimento")).as(log.tudo()).isTrue();
	}

	@Test
	void ca12_3_tipo_ausente_e_tipo_de_tipo_errado_gravam_nada() {
		postar("atend-a", msg(CLI).semMessage());
		postar("atend-a", msg(CLI).cru(Map.of("conversation", "oi"), List.of("conversation")));
		postar("atend-a", msg(CLI).cru(Map.of("conversation", "oi"), null));
		postarJson("atend-a", "{\"event\":\"messages.upsert\",\"data\":{\"key\":{\"remoteJid\":\"" + CLI + "\",\"id\":\"SEMTIPO\"},"
				+ "\"message\":{\"conversation\":\"oi\"}}}");
		aquietarAtendimento();
		assertThat(totalDeConversas()).isZero();
		assertThat(contar("mensagem", "jid <> ?", "5500000000098" + SUFIXO)).isZero();
	}

	// port: test_spec04_atendimento.py::test_midia_gravada_com_marcador (os nove tipos de :528-531 são aceitos)
	@ParameterizedTest
	@ValueSource(strings = { "videoMessage", "ptvMessage", "documentMessage", "documentWithCaptionMessage", "stickerMessage",
			"contactMessage", "contactsArrayMessage", "locationMessage", "liveLocationMessage" })
	void ca12_3_os_nove_tipos_de_midia_sao_aceitos(String tipo) {
		postar("atend-a", msg(CLI).cru(Map.of(tipo, Map.of()), tipo));
		esperarMensagens(numA, CLI, 1);
		var m = mensagensDe(numA, CLI).getFirst();
		assertThat(tipoExibido(m)).isEqualTo("midia");
		assertThat(evo.chamadas("midia")).as("nunca baixa").isEmpty();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_payload_malformado_200_sem_conversa
	@ParameterizedTest
	@ValueSource(strings = { "nao e json", "[]", "null", "42", "{\"event\": \"messages.upsert\", \"data\": []}",
			"{\"event\": \"messages.upsert\", \"data\": null}", "{\"event\": \"messages.upsert\", \"data\": 7}",
			"{\"event\": \"messages.upsert\", \"data\": {\"key\": []}}",
			"{\"event\": \"messages.upsert\", \"data\": {\"key\": null, \"message\": {\"conversation\": \"oi\"}}}",
			"{\"event\": \"messages.upsert\", \"data\": {\"key\": {\"remoteJid\": \"5542999990001@s.whatsapp.net\", \"id\": \"X\"}}}",
			"{\"event\": \"messages.upsert\", \"data\": {\"key\": {\"remoteJid\": \"5542999990001@s.whatsapp.net\", \"id\": \"Y\"}, \"message\": [], \"messageType\": \"conversation\"}}",
			"{\"event\": \"messages.upsert\", \"data\": {\"key\": {\"remoteJid\": \"5542999990001@s.whatsapp.net\", \"id\": \"Z\"}, \"message\": {\"conversation\": [\"lista\"]}, \"messageType\": \"conversation\"}}",
			"{\"event\": 5}", "{\"event\": \"messages.update\", \"data\": {}}" })
	void ca12_3_payload_malformado_da_200_e_nao_grava_nada(String corpo) throws Exception {
		var r = chamar(MockMvcRequestBuilders.post(urlDoWebhook("atend-a")).contentType(MediaType.APPLICATION_JSON)
			.content(corpo.getBytes(StandardCharsets.UTF_8)));
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r).replace(" ", "")).isEqualTo("{\"ok\":true}");
		nadaFoiGravado();
	}

	// port: test_spec04_atendimento.py::test_jid_malformado_nao_cria_nada
	@Test
	void ca12_3_jid_malformado_nao_cria_nada_nem_do_cliente_nem_do_atendente() {
		for (Object jid : new Object[] { "123456789@lid", "status@broadcast", "", "abc@s.whatsapp.net", "123@newsletter", 12345 }) {
			postar("atend-a", msg("x").chave("remoteJid", jid).texto("oi"));
			postar("atend-a", msg("x").chave("remoteJid", jid).texto("oi").deMim());
		}
		var semJid = msg("x").texto("oi");
		semJid.chave("remoteJid", null);
		postar("atend-a", semJid);
		nadaFoiGravado();
	}

	// port: test_spec04_atendimento.py::test_ca04_4_lid_com_remote_jid_alt
	@Test
	void ca12_3_lid_com_remote_jid_alt_vira_a_conversa_do_telefone() {
		postar("atend-a", msg("123456789@lid").remoteJidAlt(CLI).texto("oi"));
		esperarMensagens(numA, CLI, 1);
		assertThat(contar("conversa", "jid LIKE '%@lid'")).isZero();
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
	}

	// port: test_spec04_atendimento.py::test_numero_inativo_ignora
	@Test
	void ca12_3_numero_inativo_ignora() {
		jdbc.sql("UPDATE numero SET ativo = 0 WHERE id = ?").param(numA).update();
		postarJson("atend-a", msg(CLI).texto("oi").json());
		postarJson("atend-a", msg(CLI).deMim().texto("oi").json());
		aquietarAtendimento();
		assertThat(conversaId(numA, CLI)).isNull();
	}

	@Test
	void ca12_3_webhook_sem_token_certo_nao_trata_nada() {
		var r = chamar(MockMvcRequestBuilders.post("/webhook/evolution/atend-a/token-errado").contentType(MediaType.APPLICATION_JSON)
			.content(msg(CLI).texto("oi").json().getBytes(StandardCharsets.UTF_8)));
		assertThat(status(r)).isIn(401, 403, 404);
		aquietarAtendimento();
		assertThat(conversaId(numA, CLI)).isNull();
	}

	// port: test_spec04_atendimento.py::test_ca04_10 (instância de outro perfil) / garantia 8
	@Test
	void ca12_3_o_webhook_da_instancia_de_outro_perfil_nao_trata_nada() {
		semearNumero("sem-prefixo", "Alheia", 0, 1, "conectado", "5500000000077", null);
		var r = postarJson("sem-prefixo", msg(CLI).texto("oi").json());
		assertThat(status(r)).isIn(200, 401, 403, 404);
		aquietarAtendimento();
		assertThat(contar("conversa", "jid = ?", CLI)).isZero();
	}
}
