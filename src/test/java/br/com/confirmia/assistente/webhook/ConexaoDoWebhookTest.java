package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/** CA03.5: connection.update (D4), com o numeros.atualizar_status do Python (numeros.py:165-192) e db.py:157-168. */
class ConexaoDoWebhookTest extends BaseDeEventos {

	private static final String ANTES = "2026-10-12T08:00:00";
	private static final String TEL = "5500000000001";
	private static final String TEL2 = "5500000000002";

	private void definir(long id, String status, String statusEm, String telefone, String botLid) {
		jdbc.sql("UPDATE numero SET status = ?, status_em = ?, telefone = ?, bot_lid = ? WHERE id = ?")
				.params(status, statusEm, telefone, botLid, id).update();
	}

	private void esperarStatus(long id, String status) {
		Awaitility.await().pollInSameThread().atMost(PRAZO).untilAsserted(() -> assertThat(linha(id)).containsEntry("status", status));
	}

	private static Map<String, Object> dados(Object... pares) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	@ParameterizedTest
	@CsvSource({"open,conectado", "connecting,conectando", "close,desconectado"})
	void ca03_5_estado_vira_status_e_status_em(String estado, String esperado) {
		postar(connectionUpdate(principal(), dados("state", estado)));
		esperarStatus(idDoPrincipal, esperado);
		assertThat(linha(idDoPrincipal)).containsEntry("status_em", AGORA);
		// port: test_ca02_11_connection_update_status
	}

	static List<Arguments> estadosEstranhos() {
		var lista = new java.util.ArrayList<Arguments>();
		lista.add(Arguments.of("{\"state\":\"refused\"}"));
		lista.add(Arguments.of("{\"state\":\"OPEN\"}"));
		lista.add(Arguments.of("{\"state\":null}"));
		lista.add(Arguments.of("{\"state\":[\"open\"]}"));
		lista.add(Arguments.of("{\"state\":{\"x\":1}}"));
		lista.add(Arguments.of("{\"state\":\"\"}"));
		lista.add(Arguments.of("{}"));
		return lista;
	}

	@ParameterizedTest
	@MethodSource("estadosEstranhos")
	void ca03_5_estado_desconhecido_ou_malformado_vira_desconhecido(String data) {
		definir(idDoPrincipal, "conectado", ANTES, null, null);
		postar(principal(), "{\"event\":\"connection.update\",\"instance\":\"" + principal() + "\",\"data\":" + data + "}");
		esperarStatus(idDoPrincipal, "desconhecido");
		assertThat(linha(idDoPrincipal)).containsEntry("status_em", AGORA);
		// port: test_ca02_11_connection_update_status
	}

	@ParameterizedTest
	@ValueSource(strings = {"null", "[]", "\"close\"", "1"})
	void ca03_5_data_que_nao_e_objeto_conta_como_sem_estado(String data) {
		// Python: _dict(data) vira {}, o estado some e o status vai para "desconhecido" (o update acontece mesmo assim)
		definir(idDoPrincipal, "conectado", ANTES, TEL, null);
		postar(principal(), "{\"event\":\"connection.update\",\"data\":" + data + "}");
		esperarStatus(idDoPrincipal, "desconhecido");
		assertThat(linha(idDoPrincipal)).containsEntry("telefone", TEL);
		// port: test_connection_update_data_malformada
	}

	@Test
	void ca03_5_evento_em_maiusculas_e_normalizado() {
		postar(principal(), "{\"event\":\"CONNECTION_UPDATE\",\"data\":{\"state\":\"open\"}}");
		esperarStatus(idDoPrincipal, "conectado");
	}

	@Test
	void ca03_5_sem_instance_no_corpo_segue() {
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"open\"}}");
		esperarStatus(idDoPrincipal, "conectado");
	}

	@ParameterizedTest(name = "{0} em {1} + {2} => status_em {3}")
	@CsvSource(nullValues = "NULL", value = {
			"desconhecido, NULL, open, AGORA",
			"desconhecido, NULL, close, AGORA",
			"conectado, 2026-10-12T08:00:00, open, MANTEM",
			"conectado, 2026-10-12T08:00:00, close, AGORA",
			"conectado, 2026-10-12T08:00:00, connecting, AGORA",
			"desconectado, 2026-10-12T08:00:00, close, MANTEM",
			"desconectado, 2026-10-12T08:00:00, connecting, MANTEM",
			"desconectado, 2026-10-12T08:00:00, open, AGORA",
			"conectando, 2026-10-12T08:00:00, close, MANTEM",
			"conectando, 2026-10-12T08:00:00, connecting, MANTEM",
			"conectando, 2026-10-12T08:00:00, open, AGORA"})
	void ca03_5_status_em_so_muda_ao_cruzar_conectado_ou_se_era_nulo(String antes, String statusEmAntes, String estado,
			String regra) {
		definir(idDoPrincipal, antes, statusEmAntes, null, null);
		String esperadoStatus = Map.of("open", "conectado", "connecting", "conectando", "close", "desconectado").get(estado);
		postar(connectionUpdate(principal(), dados("state", estado)));
		esperarStatus(idDoPrincipal, esperadoStatus);
		assertThat(linha(idDoPrincipal).get("status_em")).isEqualTo(regra.equals("AGORA") ? AGORA : statusEmAntes);
		// port: db.atualizar_status_numero (db.py:157-168), via connection.update
	}

	// --- telefone e LID do wuid ---

	@Test
	void ca03_5_wuid_de_telefone_grava_o_telefone_sem_o_aparelho() {
		postar(principal(), "{\"event\":\"CONNECTION_UPDATE\",\"data\":{\"state\":\"close\",\"wuid\":\"" + TEL
				+ ":4@s.whatsapp.net\"}}");
		esperarStatus(idDoPrincipal, "desconectado");
		assertThat(linha(idDoPrincipal)).containsEntry("telefone", TEL);
		// port: test_ca02_11_close_vira_desconectado_com_telefone
	}

	@ParameterizedTest
	@ValueSource(strings = {"null", "\"lixo\"", "123", "\"\"", "\"@s.whatsapp.net\"", "[\"x\"]", "{\"a\":1}"})
	void ca03_5_wuid_ausente_ou_lixo_nao_apaga_o_telefone(String wuid) {
		definir(idDoPrincipal, "desconectado", ANTES, TEL, null);
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"open\",\"wuid\":" + wuid + "}}");
		esperarStatus(idDoPrincipal, "conectado");
		assertThat(linha(idDoPrincipal)).containsEntry("telefone", TEL);
		// port: test_ca02_11_close_vira_desconectado_com_telefone
	}

	@ParameterizedTest
	@CsvSource({"123456789012345@lid,123456789012345@lid", "123456789012345:7@lid,123456789012345@lid",
			"5500000000002@lid,5500000000002@lid"})
	void ca03_5_wuid_lid_grava_bot_lid_sem_sobrescrever_o_telefone(String wuid, String lid) {
		definir(idDoPrincipal, "desconectado", ANTES, TEL, null);
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"open\",\"wuid\":\"" + wuid + "\"}}");
		esperarStatus(idDoPrincipal, "conectado");
		assertThat(linha(idDoPrincipal)).containsEntry("telefone", TEL).containsEntry("bot_lid", lid);
		// depois, um wuid de telefone grava o telefone e não apaga o LID
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"open\",\"wuid\":\"" + TEL2
				+ "@s.whatsapp.net\"}}");
		Awaitility.await().pollInSameThread().atMost(PRAZO).untilAsserted(() -> assertThat(linha(idDoPrincipal)).containsEntry("telefone", TEL2));
		assertThat(linha(idDoPrincipal)).containsEntry("bot_lid", lid);
		// e um update sem wuid não mexe em nenhum dos dois
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"close\"}}");
		esperarStatus(idDoPrincipal, "desconectado");
		assertThat(linha(idDoPrincipal)).containsEntry("telefone", TEL2).containsEntry("bot_lid", lid);
		// port: test_v2_bot_lid_do_wuid_nao_sobrescreve_telefone
	}

	@Test
	void ca03_5_wuid_lid_sem_telefone_deixa_telefone_nulo() {
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"open\",\"wuid\":\"777777777777777@lid\"}}");
		esperarStatus(idDoPrincipal, "conectado");
		assertThat(linha(idDoPrincipal)).containsEntry("telefone", null).containsEntry("bot_lid", "777777777777777@lid");
		// port: test_v2_bot_lid_do_wuid_sem_telefone_fica_null_e_vale_na_barreira
	}

	@ParameterizedTest
	@ValueSource(strings = {"\"@lid\"", "\" @lid\"", "\":1@lid\"", "\"lixo@lid\"", "\"a@b@lid\"", "123", "null",
			"[\"1@lid\"]", "{\"id\":\"1@lid\"}", "\"1\\u0000@lid\"", "\"\\ud83d\\ude00@lid\"",
			"\"111111111111111111111111111111111@lid\""})
	void ca03_5_wuid_lid_estranho_nao_vira_bot_lid(String wuid) {
		definir(idDoPrincipal, "desconectado", ANTES, TEL2, "100000000000002@lid");
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"open\",\"wuid\":" + wuid + "}}");
		esperarStatus(idDoPrincipal, "conectado");
		assertThat(linha(idDoPrincipal)).containsEntry("telefone", TEL2).containsEntry("bot_lid", "100000000000002@lid");
		// port: test_v2_wuid_lid_estranho_nao_vira_bot_lid
	}

	@Test
	void ca03_5_wuid_lid_de_30_digitos_e_aceito_e_de_31_nao() {
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"open\",\"wuid\":\"" + "1".repeat(30)
				+ "@lid\"}}");
		esperarStatus(idDoPrincipal, "conectado");
		assertThat(linha(idDoPrincipal)).containsEntry("bot_lid", "1".repeat(30) + "@lid");
	}

	// --- isolamento e efeitos ---

	@Test
	void ca03_5_so_atualiza_o_numero_da_url() {
		long b = semearNumero(inst("b"), "conectado", ANTES);
		postar(connectionUpdate(principal(), dados("state", "close")));
		esperarStatus(idDoPrincipal, "desconectado");
		assertThat(linha(b)).containsEntry("status", "conectado").containsEntry("status_em", ANTES);
		// port: test_connection_update_so_no_numero_da_url
	}

	@Test
	void ca03_5_instance_do_corpo_diferente_e_ignorado() {
		long b = semearNumero(inst("b"), "conectado", ANTES);
		postar(inst("b"), connectionUpdate(principal(), dados("state", "close")));
		esperarQuieto();
		assertThat(linha(b)).containsEntry("status", "conectado");
		assertThat(linha(idDoPrincipal)).containsEntry("status", "desconhecido");
		// port: test_connection_update_so_no_numero_da_url
	}

	@Test
	void ca03_5_connection_update_nao_grava_webhook_evento_nem_chama_o_tratador() {
		var evento = connectionUpdate(principal(), dados("state", "open"));
		chaveDoEvento(evento);
		postar(evento);
		esperarStatus(idDoPrincipal, "conectado");
		esperarQuieto();
		assertThat(eventosGravados()).isZero();
		assertThat(totalDeEntregas()).isZero();
		assertThat(contarConversas()).isZero();
	}

	/** Um key.id no data do connection.update não vira dedupe: o evento para antes. */
	private static void chaveDoEvento(Map<String, Object> evento) {
		@SuppressWarnings("unchecked")
		var data = (Map<String, Object>) evento.get("data");
		data.put("key", Map.of("id", "CU1"));
	}

	@Test
	void ca03_5_updates_iguais_repetidos_nao_sao_deduplicados() {
		postar(connectionUpdate(principal(), dados("state", "open")));
		esperarStatus(idDoPrincipal, "conectado");
		postar(connectionUpdate(principal(), dados("state", "close")));
		esperarStatus(idDoPrincipal, "desconectado");
		postar(connectionUpdate(principal(), dados("state", "open")));
		esperarStatus(idDoPrincipal, "conectado");
	}

	// --- sessão encerrada (D4 desta spec; D8 da spec 02) ---

	private void esperarMotivo(long id, String motivo) {
		Awaitility.await().pollInSameThread().atMost(PRAZO).untilAsserted(() -> {
			JsonNode n = numeroDaLista(id);
			assertThat(n).isNotNull();
			if (motivo == null) {
				assertThat(n.get("motivo").isNull()).isTrue();
			}
			else {
				assertThat(n.get("motivo").asString()).isEqualTo(motivo);
			}
		});
	}

	private void semearConectado() {
		definir(idDoPrincipal, "conectado", ANTES, null, null);
	}

	@ParameterizedTest
	@ValueSource(strings = {"401", "\"401\"", "\" 401 \"", "\"loggedOut\"", "\"LOGGEDOUT\"", "\"loggedout\""})
	void ca03_5_close_com_401_ou_loggedout_marca_sessao_encerrada(String motivo) {
		semearConectado();
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"close\",\"statusReason\":" + motivo + "}}");
		esperarStatus(idDoPrincipal, "desconectado");
		esperarMotivo(idDoPrincipal, "sessao_encerrada");
		assertThat(numeroDaLista(idDoPrincipal).get("status").asString()).isEqualTo("desconectado");
	}

	@ParameterizedTest
	@ValueSource(strings = {"408", "440", "500", "\"timedOut\"", "\"\"", "true", "null", "401.5", "\"abc\""})
	void ca03_5_close_com_outro_motivo_nao_marca(String motivo) {
		semearConectado();
		postar(principal(), "{\"event\":\"connection.update\",\"data\":{\"state\":\"close\",\"statusReason\":" + motivo + "}}");
		esperarStatus(idDoPrincipal, "desconectado");
		esperarQuieto();
		esperarMotivo(idDoPrincipal, null);
	}

	@Test
	void ca03_5_close_sem_motivo_nao_marca() {
		semearConectado();
		postar(connectionUpdate(principal(), dados("state", "close")));
		esperarStatus(idDoPrincipal, "desconectado");
		esperarQuieto();
		esperarMotivo(idDoPrincipal, null);
	}

	@Test
	void ca03_5_401_com_estado_que_nao_e_close_nao_marca() {
		semearConectado();
		postar(connectionUpdate(principal(), dados("state", "connecting", "statusReason", 401)));
		esperarStatus(idDoPrincipal, "conectando");
		esperarQuieto();
		esperarMotivo(idDoPrincipal, null);
	}

	@Test
	void ca03_5_open_limpa_a_marca() {
		semearConectado();
		postar(connectionUpdate(principal(), dados("state", "close", "statusReason", 401)));
		esperarMotivo(idDoPrincipal, "sessao_encerrada");
		postar(connectionUpdate(principal(), dados("state", "open")));
		esperarStatus(idDoPrincipal, "conectado");
		esperarMotivo(idDoPrincipal, null);
	}

	@Test
	void ca03_5_connecting_e_close_de_queda_nao_limpam_a_marca() {
		// 35b (numeros.py:178-182): só open (e /qr, Reconectar, exclusão) limpa; um close de queda mantém a marca
		semearConectado();
		postar(connectionUpdate(principal(), dados("state", "close", "statusReason", 401)));
		esperarMotivo(idDoPrincipal, "sessao_encerrada");
		postar(connectionUpdate(principal(), dados("state", "connecting")));
		esperarStatus(idDoPrincipal, "conectando");
		esperarQuieto();
		esperarMotivo(idDoPrincipal, "sessao_encerrada");
		postar(connectionUpdate(principal(), dados("state", "close", "statusReason", 408)));
		esperarStatus(idDoPrincipal, "desconectado");
		esperarQuieto();
		esperarMotivo(idDoPrincipal, "sessao_encerrada");
	}

	@Test
	void ca03_5_a_marca_e_por_numero() {
		semearConectado();
		long b = semearNumero(inst("b"), "conectado", ANTES);
		postar(connectionUpdate(principal(), dados("state", "close", "statusReason", 401)));
		esperarMotivo(idDoPrincipal, "sessao_encerrada");
		assertThat(numeroDaLista(b).get("motivo").isNull()).isTrue();
		// o open do outro número não limpa a marca deste
		postar(inst("b"), connectionUpdate(inst("b"), dados("state", "open")));
		esperarQuieto();
		esperarMotivo(idDoPrincipal, "sessao_encerrada");
	}

	@Test
	void ca03_5_close_401_com_instance_diferente_no_corpo_nao_marca() {
		semearConectado();
		semearNumero(inst("b"));
		postar(inst("b"), "{\"event\":\"connection.update\",\"instance\":\"" + principal()
				+ "\",\"data\":{\"state\":\"close\",\"statusReason\":401}}");
		esperarQuieto();
		esperarMotivo(idDoPrincipal, null);
	}
}
