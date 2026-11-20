package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CA07.18: desconectar, /status e DELETE (spec 02) com os efeitos em memoria do Python (D8 revista, numeros.py:579-619). */
class RotasDaSpec02ComEstadoNovoTest extends BaseDeConexao {

	// port: test_ca35_4_desconectar_pelo_painel_nao_reconecta_sozinho (efeitos em memoria)
	@Test
	void ca07_18_desconectar_grava_o_motivo_401_para_a_reconexao_e_apaga_o_qr() {
		long id = numero("b", "open", "conectado", "2026-10-12T09:00:00");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(estado.motivoDaQueda("b")).isEqualTo("401");
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.pareamentoDe(id)).isEmpty();
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
	}

	@Test
	void ca07_18_desconectar_tira_a_reconexao_automatica_que_ja_estava_marcada() {
		evo.qrNoConnect(false);
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		verificacao.verificarNumeros();
		assertThat(motivoDe(id)).isEqualTo("reconectando");
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(proximaTentativaDe(id)).isNull();
	}

	@Test
	void ca07_18_com_a_evolution_fora_o_desconectar_nao_muda_o_estado_em_memoria() {
		long id = numero("b", "open", "conectado", "2026-10-12T09:00:00");
		evo.falhar("logout", "500");
		assertThat(status(desconectar(id))).isEqualTo(502);
		assertThat(estado.motivoDaQueda("b")).isNull();
		assertThat(statusDe(id)).isEqualTo("conectado");
	}

	@Test
	void ca07_18_status_com_open_tira_o_pareamento_e_nao_limpa_a_marca() {
		long id = numero("b", "open");
		estado.marcarPareamento(id);
		conexao(id, "close", 401);
		assertThat(estado.sessaoEncerrada("b")).isTrue();
		var r = consultarStatus(id);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectado");
		assertThat(estado.pareamentoDe(id)).as("o /status com open tira o pareamento").isEmpty();
		assertThat(estado.sessaoEncerrada("b")).as("e nao limpa a marca (D8, numeros.py:593-594)").isTrue();
		// um close depois mostra sessao_encerrada de novo, como no Python
		evo.instancias().get("b").estado = "close";
		assertThat(status(consultarStatus(id))).isEqualTo(200);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
	}

	@Test
	void ca07_18_status_com_connecting_ou_close_nao_tira_o_pareamento() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		consultarStatus(id);
		assertThat(estado.pareamentoDe(id)).isPresent();
	}

	// port: test_delete_limpa_pareamento
	@Test
	void ca07_18_delete_limpa_o_pareamento_e_esquece_o_estado() {
		long id = numero("b", "close");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		assertThat(status(delete(id))).isEqualTo(200);
		assertThat(estado.pareamentoDe(id)).isEmpty();
		assertThat(estado.qrAtual("b")).isEmpty();
	}

	private void marcar(long id, String status, String statusEm) {
		jdbc.sql("UPDATE numero SET status = ?, status_em = ? WHERE id = ?").params(status, statusEm, id).update();
	}

	// port: test_volta1_status_em_sequencia_so_muda_na_primeira_transicao
	@Test
	void ca07_18_status_em_so_muda_na_primeira_transicao_pelo_get_status() {
		long id = numero("b", "open");
		String antigo = ha(60);
		marcar(id, "conectado", antigo);
		assertThat(corpo(consultarStatus(id)).get("status_em").asString()).isEqualTo(antigo);
		evo.instancias().get("b").estado = "connecting";
		var n = corpo(consultarStatus(id));
		assertThat(n.get("status").asString()).isEqualTo("conectando");
		assertThat(n.get("status_em").asString()).isNotEqualTo(antigo).isEqualTo("2026-10-12T10:00:00");
		String recuado = ha(10);
		marcar(id, "conectando", recuado);
		evo.instancias().get("b").estado = "close";
		n = corpo(consultarStatus(id));
		assertThat(n.get("status").asString()).isEqualTo("desconectado");
		assertThat(n.get("status_em").asString()).isEqualTo(recuado);
		evo.instancias().get("b").estado = "connecting";
		n = corpo(consultarStatus(id));
		assertThat(n.get("status").asString()).isEqualTo("conectando");
		assertThat(n.get("status_em").asString()).isEqualTo(recuado);
	}

	// port: test_volta1_desconectar_de_conectando_nao_renova
	@Test
	void ca07_18_desconectar_a_partir_de_conectando_nao_renova_o_status_em() {
		long id = numero("b", "open");
		String antigo = ha(30);
		marcar(id, "conectando", antigo);
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(statusDe(id)).isEqualTo("desconectado");
		assertThat(linha(id).get("status_em")).isEqualTo(antigo);
	}

	@Test
	void ca07_18_delete_com_a_evolution_fora_nao_esquece_nada() {
		long id = numero("b", "close");
		estado.marcarPareamento(id);
		evo.falhar("delete", "500");
		assertThat(status(delete(id))).isEqualTo(502);
		assertThat(estado.pareamentoDe(id)).isPresent();
		assertThat(linha(id)).isNotNull();
	}
}
