package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/** CA07.8: GET /api/numeros/{id}/qr no PESSOAL (numeros.py:545-563). */
class QrDoNumeroTest extends BaseDeConexao {

	private void exigirConectando(JsonNode c, String qr) {
		assertThat(c.propertyNames()).containsExactly("status", "qr");
		assertThat(c.get("status").asString()).isEqualTo("conectando");
		if (qr == null) {
			assertThat(c.get("qr").isNull()).isTrue();
		}
		else {
			assertThat(c.get("qr").propertyNames()).containsExactly("base64", "expira_em");
			assertThat(c.get("qr").get("base64").asString()).isEqualTo(qr);
			assertThat(c.get("qr").get("expira_em").asString()).isEqualTo(agoraMais(20)); // numeros.py:416-419: expira_em = agora + 20 s
		}
	}

	// port: test_ca03_3_qr_conectado_quando_evolution_aberta
	@Test
	void ca07_8_evolution_open_devolve_conectado_sem_qr_e_marca_o_numero() {
		long id = semearNumero("b", "conectando", "2026-10-12T09:00:00");
		evo.instancia("b", "open", JID_A);
		var r = qr(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"conectado\",\"qr\":null}");
		assertThat(statusDe(id)).isEqualTo("conectado");
		assertThat(connects()).isZero();
		assertThat(estado.pareamentoDe(id)).isEmpty();
	}

	// port: test_ca35_1_qr_com_connecting_nao_chama_connect_e_devolve_o_do_webhook, test_ca03_3_qr_conectando_devolve_qr_do_cache_sem_chamar_connect
	@Test
	void ca07_8_connecting_devolve_o_qr_do_webhook_sem_chamar_connect_e_grava_conectando() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(7));
		var r = qr(id);
		assertThat(status(r)).isEqualTo(200);
		exigirConectando(corpo(r), qrPng(7));
		assertThat(connects()).isZero();
		assertThat(statusDe(id)).isEqualTo("conectando");
	}

	// port: test_ca35_1_qr_com_connecting_sem_qr_devolve_null_sem_connect, test_ca03_3_qr_evolution_ainda_sem_qr_devolve_null
	@Test
	void ca07_8_connecting_sem_qr_devolve_null_com_status_conectando_gravado_e_sem_connect() {
		long id = numero("b", "connecting");
		var r = qr(id);
		assertThat(status(r)).isEqualTo(200);
		exigirConectando(corpo(r), null);
		assertThat(connects()).isZero();
		assertThat(statusDe(id)).isEqualTo("conectando");
	}

	// port: test_ca35_1_qr_da_ultima_resposta_do_connect_vale_no_connecting
	@Test
	void ca07_8_o_qr_da_ultima_resposta_do_connect_vale_enquanto_estiver_connecting() {
		long id = numero("b", "close");
		var primeira = qr(id);
		exigirConectando(corpo(primeira), qrPng(1));
		assertThat(connects()).isEqualTo(1);
		var segunda = qr(id); // a falsa deixou a instancia em connecting
		exigirConectando(corpo(segunda), qrPng(1));
		assertThat(connects()).as("connecting nunca chama o connect").isEqualTo(1);
	}

	// port: test_ca03_3_qr_novo_do_webhook_substitui_o_do_cache, test_ca35_8_qr_novo_substitui_e_renova_o_prazo
	@Test
	void ca07_8_um_qr_novo_do_webhook_substitui_o_anterior_e_renova_o_prazo_de_60_s() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		avancar(50);
		qrcode(id, qrPng(2));
		avancar(50); // 100 s do primeiro, 50 s do segundo
		exigirConectando(corpo(qr(id)), qrPng(2));
	}

	// port: test_ca35_8_qr_expira_em_60s
	@Test
	void ca07_8_o_qr_em_memoria_vale_60_s_e_a_60_s_ainda_vale_a_61_s_nao() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		avancar(60);
		exigirConectando(corpo(qr(id)), qrPng(1)); // > 60 s expira: 60 s exatos ainda vale
		avancar(1);
		exigirConectando(corpo(qr(id)), null);
		assertThat(estado.qrAtual("b")).isEmpty();
	}

	// port: test_ca35_1_via_http_polling_de_3s_nunca_gera_connect
	@Test
	void ca07_8_polling_do_painel_a_cada_3_s_com_connecting_nunca_gera_connect() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(5));
		for (int i = 0; i < 20; i++) {
			var r = qr(id);
			assertThat(status(r)).isEqualTo(200);
			assertThat(corpo(r).get("status").asString()).isEqualTo("conectando");
			avancar(3);
		}
		assertThat(connects()).isZero();
	}

	// port: test_ca35_1_qr_com_estado_desconhecido_nao_chama_connect, test_qr_estado_desconhecido_da_evolution_segue_pedindo_qr
	@ParameterizedTest
	@ValueSource(strings = { "refused", "unknown", "", "OPEN", "Close", "paused" })
	void ca07_8_estado_fora_do_mapa_segue_o_caminho_do_connecting_sem_connect(String estadoDaEvolution) {
		long id = numero("b", estadoDaEvolution);
		estado.marcarPareamento(id);
		qrcode(id, qrPng(3));
		var r = qr(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		exigirConectando(corpo(r), qrPng(3));
		assertThat(connects()).isZero();
	}

	@Test
	void ca07_8_estado_close_chama_um_connect_so_e_devolve_o_qr_dele() {
		long id = numero("b", "close");
		exigirConectando(corpo(qr(id)), qrPng(1));
		assertThat(connects()).isEqualTo(1);
		assertThat(statusDe(id)).isEqualTo("conectando");
		assertThat(estado.pareamentoDe(id)).isPresent();
	}

	@Test
	void ca07_8_close_logo_depois_de_um_connect_nao_chama_de_novo_dentro_de_60_s_e_devolve_o_qr_vigente() {
		long id = numero("b", "close");
		qr(id);
		evo.instancias().get("b").estado = "close"; // a Evolution voltou a close
		avancar(40);
		exigirConectando(corpo(qr(id)), qrPng(1)); // o QR de 40 s atras ainda vale (60 s)
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_borda1_qr_antes_dos_cinco_minutos_ainda_da_qr
	@Test
	void ca07_8_ate_5_min_do_pareamento_ainda_devolve_conectando() {
		long id = numero("b", "close");
		qr(id);
		avancar(300); // > 300 s e que vence: 300 s exatos ainda vale
		var r = qr(id);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectando");
	}

	// port: test_borda1_qr_cinco_minutos_sem_conectar_vira_desconectado
	@Test
	void ca07_8_passado_o_prazo_devolve_desconectado_sem_qr_e_sem_connect() {
		long id = numero("b", "close");
		qr(id);
		assertThat(connects()).isEqualTo(1);
		avancar(301);
		evo.instancias().get("b").estado = "close";
		var r = qr(id);
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"desconectado\",\"qr\":null}");
		assertThat(connects()).as("passado o prazo, nenhum connect").isEqualTo(1);
	}

	// port: test_ca35b_3_pedir_o_qr_depois_da_perda_limpa_a_marca_e_faz_um_connect
	@Test
	void ca07_8_pedir_o_qr_depois_da_sessao_perdida_limpa_a_marca_e_faz_um_connect() {
		long id = numero("b", "close");
		qrcode(id, qrPng(9)); // sem pareamento: sessao perdida
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		exigirConectando(corpo(qr(id)), qrPng(1));
		assertThat(connects()).isEqualTo(1);
		assertThat(motivoDe(id)).isNull();
		assertThat(estado.sessaoEncerrada("b")).isFalse();
	}

	@Test
	void ca07_8_o_pareamento_comeca_no_primeiro_qr_se_ainda_nao_havia() {
		long id = numero("b", "connecting");
		assertThat(estado.pareamentoDe(id)).isEmpty();
		qr(id);
		assertThat(estado.pareamentoDe(id)).isPresent();
	}

	// port: test_borda1_leu_o_qr_depois_do_prazo_conta_como_conectado
	@Test
	void ca07_8_se_a_evolution_disser_open_depois_do_prazo_conta_como_conectado() {
		long id = numero("b", "close");
		qr(id);
		avancar(400);
		evo.instancias().get("b").estado = "open";
		var r = qr(id);
		assertThat(texto(r)).isEqualTo("{\"status\":\"conectado\",\"qr\":null}");
		assertThat(statusDe(id)).isEqualTo("conectado");
	}

	// port: test_qr_com_base64_malicioso_ou_tipo_errado_nao_passa
	@ParameterizedTest
	@ValueSource(strings = { "\"data:text/html;base64,PGh0bWw+\"", "\"javascript:alert(1)\"", "{\"a\":1}", "12345", "true",
			"[\"AAAA\"]", "\"<script>alert(1)</script>\"", "\"data:image/svg+xml;base64,PHN2Zz4=\"" })
	void ca07_8_base64_malicioso_ou_de_tipo_errado_no_connect_da_qr_nulo(String valor) {
		long id = numero("b", "close");
		evo.corpoDoConnect("{\"base64\":" + valor + "}");
		var r = qr(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		exigirConectando(corpo(r), null);
		assertThat(texto(r)).doesNotContain("javascript").doesNotContain("text/html").doesNotContain("script");
		assertThat(estado.qrAtual("b")).isEmpty();
	}

	// port: test_ca35_8_qr_de_uma_instancia_nao_aparece_na_outra
	@Test
	void ca07_8_o_qr_de_um_numero_nunca_aparece_no_outro() {
		long b = numero("b", "connecting");
		long c = numero("c", "connecting");
		estado.marcarPareamento(b);
		estado.marcarPareamento(c);
		qrcode(b, qrPng(11));
		exigirConectando(corpo(qr(c)), null);
		exigirConectando(corpo(qr(b)), qrPng(11));
		qrcode(c, qrPng(22));
		exigirConectando(corpo(qr(b)), qrPng(11));
		exigirConectando(corpo(qr(c)), qrPng(22));
	}

	@Test
	void ca07_8_o_qr_nunca_vai_para_get_api_numeros_nem_para_o_banco() {
		long id = numero("b", "close");
		assertThat(status(qr(id))).isEqualTo(200);
		assertThat(evo.qrsEmitidos()).isNotEmpty();
		var lista = get("/api/numeros");
		assertThat(texto(lista)).doesNotContain(QR_PREFIXO).doesNotContain("base64");
		assertThat(despejoDoBanco()).doesNotContain(QR_PREFIXO);
	}

	private static final String QR_PREFIXO = "iVBORw0KGgoQRSEGREDO";
}
