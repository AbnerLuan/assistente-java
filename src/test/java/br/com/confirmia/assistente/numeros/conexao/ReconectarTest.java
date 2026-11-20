package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CA07.9: POST /api/numeros/{id}/reconectar no PESSOAL (numeros.py:566-576). */
class ReconectarTest extends BaseDeConexao {

	// port: test_reconectar_devolve_qr_novo
	@Test
	void ca07_9_com_a_instancia_close_faz_um_connect_e_devolve_conectando_com_o_qr() {
		long id = numero("b", "close");
		var r = reconectar(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var c = corpo(r);
		assertThat(c.propertyNames()).containsExactly("status", "qr");
		assertThat(c.get("status").asString()).isEqualTo("conectando");
		assertThat(c.get("qr").get("base64").asString()).isEqualTo(qrPng(1));
		assertThat(c.get("qr").get("expira_em").asString()).isEqualTo("2026-10-12T10:00:20");
		assertThat(connects()).isEqualTo(1);
		assertThat(statusDe(id)).isEqualTo("conectando");
		assertThat(evo.chamadas("connect").getFirst().caminho()).isEqualTo("/instance/connect/b");
	}

	// port: test_reconectar_ja_aberto_devolve_conectado
	@Test
	void ca07_9_com_a_evolution_ja_open_devolve_conectado_sem_qr() {
		long id = semearNumero("b", "conectando", "2026-10-12T09:00:00");
		evo.instancia("b", "open", JID_A);
		var r = reconectar(id);
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"conectado\",\"qr\":null}");
		assertThat(statusDe(id)).isEqualTo("conectado");
		assertThat(connects()).isZero();
	}

	@Test
	void ca07_9_reinicia_o_prazo_do_pareamento() {
		long id = numero("b", "close");
		qr(id);
		long primeiro = estado.pareamentoDe(id).orElseThrow();
		avancar(250);
		evo.instancias().get("b").estado = "close";
		assertThat(status(reconectar(id))).isEqualTo(200);
		assertThat(estado.pareamentoDe(id).orElseThrow()).isEqualTo(relogio.monotonico().nanos());
		assertThat(estado.pareamentoDe(id).orElseThrow()).isGreaterThan(primeiro);
		avancar(200); // 450 s do primeiro pareamento, 200 s do reiniciado
		var r = qr(id);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectando");
	}

	@Test
	void ca07_9_logo_em_seguida_nao_faz_segundo_connect() {
		long id = numero("b", "close");
		reconectar(id);
		evo.instancias().get("b").estado = "close";
		var r = reconectar(id);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectando");
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35b_3_reconectar_depois_da_perda_limpa_a_marca, test_ca35_4_conectar_limpa_o_logout_anterior
	@Test
	void ca07_9_limpa_a_marca_de_sessao_encerrada() {
		long id = numero("b", "close");
		conexao(id, "close", 401);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(status(reconectar(id))).isEqualTo(200);
		assertThat(motivoDe(id)).isNull();
		assertThat(estado.sessaoEncerrada("b")).isFalse();
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35c_2_reconectar_pelo_painel_depois_da_marca_limpa_e_serve
	@Test
	void ca07_9_depois_da_sessao_perdida_limpa_a_marca_e_serve_o_qr() {
		long id = numero("b", "close");
		qrcode(id, qrPng(9)); // sem pareamento: sessao perdida
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		avancar(31);
		var r = reconectar(id);
		assertThat(corpo(r).get("qr").get("base64").asString()).isEqualTo(qrPng(1));
		assertThat(motivoDe(id)).isNull();
	}

	@Test
	void ca07_9_limpa_a_reconexao_automatica_antes_do_connect_dentro_do_lock_mesmo_se_o_connect_falhar() {
		evo.qrNoConnect(false); // queda com a sessao valida: o connect responde sem QR
		long id = numero("b", "close", "desconectado", "2026-10-12T10:00:00");
		verificacao.verificarNumeros(); // reconexao automatica no 1
		assertThat(motivoDe(id)).isEqualTo("reconectando");
		evo.zerar();
		evo.instancia("b", "close", null);
		evo.falhar("connect", "500");
		avancar(61);
		espera502(reconectar(id), "evolution_indisponivel");
		assertThat(motivoDe(id)).as("a espera foi limpa antes do connect, que falhou").isNull();
	}

	@Test
	void ca07_9_connect_que_falha_da_502_e_nao_muda_o_status() {
		long id = numero("b", "close");
		evo.falhar("connect", "500");
		espera502(reconectar(id), "evolution_indisponivel");
		assertThat(statusDe(id)).isEqualTo("desconhecido");
	}

	@Test
	void ca07_9_a_resposta_do_connect_sem_qr_devolve_conectando_com_qr_nulo() {
		long id = numero("b", "close");
		evo.qrNoConnect(false);
		var r = reconectar(id);
		assertThat(texto(r)).isEqualTo("{\"status\":\"conectando\",\"qr\":null}");
		assertThat(statusDe(id)).isEqualTo("conectando");
	}
}
