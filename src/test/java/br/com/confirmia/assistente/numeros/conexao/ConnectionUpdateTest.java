package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA07.12: connection.update completo (D8, numeros.py:152-191): motivo da queda, marca de sessao encerrada, open. */
class ConnectionUpdateTest extends BaseDeConexao {

	private void aplicar(long id, String json) {
		maquina.atualizarStatus(num(id), JSON.readTree(json));
	}

	/** _motivo_da_queda: o statusReason como o Python le (inteiro, texto de digitos, texto minusculo). */
	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "NULO", value = { "401|401", "408|408", "440|440", "\"401\"|401", "\" 408 \"|408",
			"\"440\"|440", "\"loggedOut\"|loggedout", "\"LOGGEDOUT\"|loggedout", "\"  LoggedOut \"|loggedout",
			"\"conflict\"|conflict", "true|NULO", "false|NULO", "\"\"|NULO", "\"   \"|NULO", "null|NULO", "1.5|NULO",
			"[401]|NULO", "{\"a\":1}|NULO" })
	void ca07_12_o_motivo_vem_de_status_reason_inteiro_texto_de_digitos_ou_texto_minusculo(String literal, String esperado) {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":" + literal + "}");
		assertThat(estado.motivoDaQueda("b")).isEqualTo(esperado);
	}

	@Test
	void ca07_12_sem_status_reason_o_close_guarda_motivo_nulo() {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"close\"}");
		assertThat(estado.motivoDaQueda("b")).isNull();
		assertThat(statusDe(id)).isEqualTo("desconectado");
	}

	// port: test_ca35_4_logout_nunca_reconecta_e_vira_sessao_encerrada (parte do motivo)
	@ParameterizedTest
	@ValueSource(strings = { "401", "\"401\"", "\"loggedOut\"", "\"loggedout\"", "\" 401 \"" })
	void ca07_12_close_com_401_ou_loggedout_deixa_motivo_sessao_encerrada_em_get_api_numeros(String literal) {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":" + literal + "}");
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(statusDe(id)).isEqualTo("desconectado");
		assertThat(estado.sessaoEncerrada("b")).isTrue();
	}

	@Test
	void ca07_12_o_motivo_so_aparece_fora_do_conectado() {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":401}");
		aplicar(id, "{\"state\":\"open\"}");
		assertThat(motivoDe(id)).isNull();
		aplicar(id, "{\"state\":\"close\",\"statusReason\":408}");
		assertThat(motivoDe(id)).isNull();
	}

	// port: test_ca35b_1_close_de_queda_depois_da_d1_nao_apaga_a_marca
	@Test
	void ca07_12_close_de_queda_depois_do_logout_nao_apaga_a_marca() {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":401}");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":408}");
		aplicar(id, "{\"state\":\"close\"}");
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(estado.motivoDaQueda("b")).isEqualTo("401");
	}

	// port: test_ca35_4_close_401_sobre_queda_marca_e_queda_sobre_queda_troca_o_motivo
	@Test
	void ca07_12_logout_sobre_queda_marca_e_queda_sobre_queda_troca_o_motivo() {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":408}");
		assertThat(estado.motivoDaQueda("b")).isEqualTo("408");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":515}");
		assertThat(estado.motivoDaQueda("b")).isEqualTo("515");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":\"loggedOut\"}");
		assertThat(estado.motivoDaQueda("b")).isEqualTo("loggedout");
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
	}

	// port: test_ca35b_1_open_limpa_a_marca_da_d1
	@Test
	void ca07_12_open_limpa_qr_motivo_e_a_marca() {
		long id = numero("b", "close");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		aplicar(id, "{\"state\":\"close\",\"statusReason\":401}");
		aplicar(id, "{\"state\":\"open\"}");
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.motivoDaQueda("b")).isNull();
		assertThat(estado.sessaoEncerrada("b")).isFalse();
	}

	@Test
	void ca07_12_open_limpa_a_reconexao_automatica() {
		evo.qrNoConnect(false);
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		verificacao.verificarNumeros();
		assertThat(motivoDe(id)).isEqualTo("reconectando");
		aplicar(id, "{\"state\":\"open\"}");
		evo.instancias().get("b").estado = "close"; // cai de novo
		aplicar(id, "{\"state\":\"close\",\"statusReason\":408}");
		assertThat(motivoDe(id)).as("a espera foi zerada pelo open").isNull();
	}

	@Test
	void ca07_12_o_ultimo_ativo_e_marcado_menos_no_close_com_401_ou_loggedout() {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"close\",\"statusReason\":401}");
		assertThat(estado.ultimoAtivo("b")).isEmpty();
		aplicar(id, "{\"state\":\"close\",\"statusReason\":\"loggedOut\"}");
		assertThat(estado.ultimoAtivo("b")).isEmpty();
		aplicar(id, "{\"state\":\"open\",\"statusReason\":401}"); // 401 num open nao e logout
		assertThat(estado.ultimoAtivo("b")).isPresent();
	}

	@ParameterizedTest
	@CsvSource({ "open,conectado", "connecting,conectando", "close,desconectado", "lixo,desconhecido", "'',desconhecido" })
	void ca07_12_o_status_gravado_segue_a_spec_03(String state, String esperado) {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"" + state + "\"}");
		assertThat(statusDe(id)).isEqualTo(esperado);
	}

	@Test
	void ca07_12_state_de_tipo_errado_ou_ausente_vira_desconhecido() {
		long id = semearNumero("b", "conectado", "2026-10-12T09:00:00");
		for (String data : new String[] { "{\"state\":1}", "{\"state\":null}", "{\"state\":[\"open\"]}", "{}" }) {
			aplicar(id, data);
			assertThat(statusDe(id)).as(data).isEqualTo("desconhecido");
		}
	}

	@Test
	void ca07_12_o_wuid_grava_telefone_e_lid() {
		long id = numero("b", "close");
		aplicar(id, "{\"state\":\"open\",\"wuid\":\"" + JID_A + "\"}");
		assertThat(linha(id).get("telefone")).isEqualTo("5500000000001");
		aplicar(id, "{\"state\":\"open\",\"wuid\":\"" + LID_A + "\"}");
		assertThat(linha(id).get("bot_lid")).isEqualTo(LID_A);
	}

	// port: test_ca35_5_payload_sem_nada_nao_quebra
	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"state\":null,\"statusReason\":null,\"wuid\":null}", "{\"state\":{},\"wuid\":5}",
			"{\"statusReason\":[1],\"wuid\":[]}" })
	void ca07_12_payload_sem_nada_ou_de_tipo_errado_nao_quebra(String data) {
		long id = numero("b", "close");
		maquina.atualizarStatus(num(id), JSON.readTree(data));
		assertThat(linha(id)).isNotNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "null", "[]", "\"x\"", "7", "{\"state\":\"open\",\"statusReason\":{\"a\":1}}" })
	void ca07_12_pelo_receptor_qualquer_payload_autenticado_responde_200(String data) {
		numero("b", "close");
		esperar200(postarEventoCru("b", tokenDoWebhook("b"), "{\"event\":\"connection.update\",\"instance\":\"b\",\"data\":" + data + "}"));
	}

	@Test
	void ca07_12_pelo_receptor_close_401_deixa_a_marca_e_open_a_tira() {
		long id = numero("b", "close");
		esperar200(postarEvento("b", "connection.update", mapa("state", "close", "statusReason", 401)));
		esperar(() -> "sessao_encerrada".equals(motivoDe(id)));
		esperar200(postarEvento("b", "connection.update", mapa("state", "open", "wuid", JID_A)));
		esperar(() -> "conectado".equals(statusDe(id)));
		assertThat(estado.sessaoEncerrada("b")).isFalse();
		assertThat(linha(id).get("telefone")).isEqualTo("5500000000001");
	}

	@Test
	void ca07_20_pelo_receptor_instancia_de_outro_perfil_responde_200_e_nao_muda_nada() {
		long id = semearNumero("atend-b", "desconhecido", null);
		esperar200(postarEvento("atend-b", "connection.update", mapa("state", "close", "statusReason", 401)));
		assentar();
		assertThat(statusDe(id)).isEqualTo("desconhecido");
		assertThat(estado.motivoDaQueda("atend-b")).isNull();
		assertThat(estado.ultimoAtivo("atend-b")).isEmpty();
	}

	// ---------------------------------------------------------------- status_em pela connection.update (volta1)

	private void marcar(long id, String status, String statusEm) {
		jdbc.sql("UPDATE numero SET status = ?, status_em = ? WHERE id = ?").params(status, statusEm, id).update();
	}

	// port: test_volta1_status_em_sequencia_via_connection_update
	@Test
	void ca07_12_status_em_so_muda_na_primeira_transicao_pela_connection_update() {
		long id = numero("b", "close");
		String antigo = ha(60);
		marcar(id, "conectado", antigo);
		aplicar(id, "{\"state\":\"connecting\"}");
		assertThat(linha(id).get("status_em")).isNotEqualTo(antigo);
		String recuado = ha(10);
		marcar(id, "conectando", recuado);
		for (String[] par : new String[][] { { "close", "desconectado" }, { "connecting", "conectando" },
				{ "lixo", "desconhecido" }, { "close", "desconectado" } }) {
			aplicar(id, "{\"state\":\"" + par[0] + "\"}");
			assertThat(statusDe(id)).isEqualTo(par[1]);
			assertThat(linha(id).get("status_em")).as(par[0]).isEqualTo(recuado);
		}
	}

	// port: test_volta1_desconhecido_para_conectado_renova, test_volta1_voltar_a_conectado_renova
	@Test
	void ca07_12_voltar_a_conectado_renova_e_ficar_conectado_nao_renova() {
		long id = numero("b", "close");
		String antigo = ha(30);
		marcar(id, "desconectado", antigo);
		aplicar(id, "{\"state\":\"open\"}");
		assertThat(linha(id).get("status_em")).isEqualTo("2026-10-12T10:00:00");
		String recuado = ha(7);
		marcar(id, "conectado", recuado);
		aplicar(id, "{\"state\":\"open\"}");
		assertThat(linha(id).get("status_em")).isEqualTo(recuado);
		marcar(id, "desconhecido", antigo);
		aplicar(id, "{\"state\":\"open\"}");
		assertThat(linha(id).get("status_em")).isNotEqualTo(antigo);
	}

	// port: test_volta1_desconhecido_para_desconectado_nao_renova
	@Test
	void ca07_12_desconhecido_para_desconectado_nao_renova() {
		long id = numero("b", "close");
		String antigo = ha(30);
		marcar(id, "desconhecido", antigo);
		aplicar(id, "{\"state\":\"close\"}");
		assertThat(statusDe(id)).isEqualTo("desconectado");
		assertThat(linha(id).get("status_em")).isEqualTo(antigo);
	}

	// port: test_volta1_status_em_nulo_sempre_preenche
	@Test
	void ca07_12_status_em_nulo_sempre_preenche() {
		long id = numero("b", "close");
		marcar(id, "desconectado", null);
		aplicar(id, "{\"state\":\"close\"}");
		assertThat(linha(id).get("status_em")).isEqualTo("2026-10-12T10:00:00");
	}
}
