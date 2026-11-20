package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * CA07.14: reconexao automatica pela verificacao periodica (CA35.4, 35b, 35c). Quase todos os cenarios usam
 * {@code qrNoConnect(false)} (35c D5): o connect responde sem QR, como numa queda com a sessao valida.
 */
@ExtendWith(OutputCaptureExtension.class)
class ReconexaoAutomaticaTest extends BaseDeConexao {

	private static final String SEIS = "Instância b: 6 reconexões automáticas sem conectar: leia o QR de novo";

	private long fechado() {
		evo.qrNoConnect(false);
		return numero("b", "close", "desconectado", "2026-10-12T09:00:00");
	}

	/** Um ciclo da verificacao com a Evolution dizendo close (a falsa deixa a instancia em connecting apos o connect). */
	private void ciclo() {
		evo.instancias().get("b").estado = "close";
		verificacao.verificarNumeros();
	}

	// port: test_ca35_4_motivos_que_reconectam
	@ParameterizedTest
	@ValueSource(ints = { 408, 428, 500, 503, 515, 440 })
	void ca07_14_queda_que_nao_e_logout_ganha_connect_com_motivo_automatica(int motivo) {
		long id = fechado();
		conexao(id, "close", motivo);
		avancar(31); // fora da janela de 30 s da atividade
		ciclo();
		assertThat(connects()).isEqualTo(1);
		assertThat(estado.origemDoConnect("b")).hasValue("automática");
	}

	@Test
	void ca07_14_close_sem_motivo_tambem_reconecta() {
		fechado();
		ciclo();
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_4_esperas_de_1_2_5_10_30_min
	@Test
	void ca07_14_esperas_de_1_2_5_10_e_30_min_com_a_proxima_tentativa_na_saida() {
		long id = fechado();
		long[] esperas = { 60, 120, 300, 600, 1800 };
		for (int k = 0; k < esperas.length; k++) {
			ciclo();
			assertThat(connects()).as("tentativa " + (k + 1)).isEqualTo(k + 1);
			assertThat(motivoDe(id)).isEqualTo("reconectando");
			assertThat(proximaTentativaDe(id)).isEqualTo(agoraMais(esperas[k]));
			avancar(esperas[k] - 1);
			ciclo();
			assertThat(connects()).as("1 s antes do devido, nada sai").isEqualTo(k + 1);
			avancar(1);
		}
	}

	// port: test_ca35_4_espera_volta_ao_comeco_quando_conecta
	@Test
	void ca07_14_a_espera_volta_ao_comeco_quando_conecta() {
		long id = fechado();
		ciclo();
		avancar(60);
		ciclo(); // 2a tentativa: espera de 120
		assertThat(proximaTentativaDe(id)).isEqualTo(agoraMais(120));
		evo.instancias().get("b").estado = "open";
		verificacao.verificarNumeros(); // open: limpa a reconexao
		assertThat(motivoDe(id)).isNull();
		// Python test_ca35_4: avanca 120 s e depois JANELA_POS_PAREAMENTO + 1 (31 s) para sair da janela do ultimo connect
		avancar(120);
		evo.instancias().get("b").estado = "close";
		avancar(31);
		ciclo(); // cai de novo: volta a 1 min
		assertThat(proximaTentativaDe(id)).isEqualTo(agoraMais(60));
	}

	// port: test_ca35_4_proxima_tentativa_aparece_em_api_numeros
	@Test
	void ca07_14_na_saida_motivo_reconectando_e_proxima_tentativa_no_isoformat_sem_fuso() {
		long id = fechado();
		ciclo();
		var n = numeroDaLista(id);
		assertThat(n.get("motivo").asString()).isEqualTo("reconectando");
		assertThat(n.get("proxima_tentativa").asString()).isEqualTo("2026-10-12T10:01:00");
		assertThat(n.get("proxima_tentativa").asString()).doesNotContain("+").doesNotContain("Z");
		assertThat(n.get("aviso").isNull()).isTrue();
	}

	// port: test_ca35_4_logout_nunca_reconecta_e_vira_sessao_encerrada
	@ParameterizedTest
	@ValueSource(strings = { "401", "\"loggedOut\"", "\"401\"" })
	void ca07_14_logout_nunca_reconecta(String literal) {
		long id = fechado();
		maquina.atualizarStatus(num(id), JSON.readTree("{\"state\":\"close\",\"statusReason\":" + literal + "}"));
		for (int i = 0; i < 3; i++) {
			avancar(2000);
			ciclo();
		}
		assertThat(connects()).isZero();
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
	}

	// port: test_ca35_4_logout_depois_de_queda_comum_para_de_tentar
	@Test
	void ca07_14_logout_depois_de_queda_comum_para_de_tentar() {
		long id = fechado();
		ciclo();
		assertThat(connects()).isEqualTo(1);
		conexao(id, "close", 401);
		avancar(2000);
		ciclo();
		assertThat(connects()).isEqualTo(1);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
	}

	// port: test_ca35_4_conectar_limpa_o_logout_anterior
	@Test
	void ca07_14_reconectar_pelo_painel_limpa_o_logout_e_volta_a_reconectar_sozinho() {
		long id = fechado();
		conexao(id, "close", 401);
		reconectar(id);
		assertThat(motivoDe(id)).isNull();
		avancar(2000); // pareamento e janelas vencidos
		conexao(id, "close", 408);
		avancar(31);
		int antes = connects();
		ciclo();
		assertThat(connects()).isEqualTo(antes + 1);
	}

	// port: test_ca35_4_desconectar_pelo_painel_nao_reconecta_sozinho
	@Test
	void ca07_14_desconectar_pelo_painel_nao_reconecta_sozinho() {
		long id = numero("b", "open", "conectado", "2026-10-12T09:00:00");
		assertThat(status(desconectar(id))).isEqualTo(200);
		avancar(2000);
		ciclo();
		assertThat(connects()).isZero();
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
	}

	// port: test_ca35_4_nao_reconecta_instancia_conectada_nem_connecting
	@ParameterizedTest
	@ValueSource(strings = { "open", "connecting" })
	void ca07_14_nao_reconecta_instancia_conectada_nem_connecting(String state) {
		fechado();
		evo.instancias().get("b").estado = state;
		verificacao.verificarNumeros();
		assertThat(connects()).isZero();
	}

	// port: test_ca35_4_numero_inativo_nao_e_reconectado
	@Test
	void ca07_14_numero_inativo_nao_e_reconectado() {
		long id = fechado();
		jdbc.sql("UPDATE numero SET ativo = 0 WHERE id = ?").param(id).update();
		verificacao.verificarNumeros();
		assertThat(connects()).isZero();
		assertThat(evo.chamadas("state").stream().filter(p -> p.caminho().endsWith("/b"))).isEmpty();
	}

	@Test
	void ca07_14_pareamento_em_andamento_nao_reconecta_e_vencido_reconecta() {
		long id = fechado();
		estado.marcarPareamento(id);
		avancar(300);
		ciclo();
		assertThat(connects()).as("ate 300 s o pareamento vale").isZero();
		avancar(1);
		ciclo();
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_10_pessoal_nao_reconecta_instancia_atend
	@Test
	void ca07_20_pessoal_nao_reconecta_nem_consulta_instancia_atend() {
		long id = semearNumero("atend-b", "desconectado", "2026-10-12T09:00:00");
		evo.instancia("atend-b", "close", null);
		verificacao.verificarNumeros();
		assertThat(connects()).isZero();
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().contains("atend-b") || String.valueOf(p.consulta()).contains("atend-b"));
		assertThat(id).isPositive();
	}

	// ---------------------------------------------------------------- 35c

	// port: test_ca35c_1_qr_na_resposta_do_connect_automatico_marca_sessao_e_para
	@Test
	void ca07_14_connect_automatico_com_qr_na_resposta_marca_sessao_perdida_sem_guardar_o_qr(CapturedOutput saida) {
		evo.qrNoConnect(true);
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		verificacao.verificarNumeros();
		assertThat(connects()).isEqualTo(1);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(saida.getAll()).contains("Instância b: connect automático respondeu com QR");
		assertThat(saida.getAll()).doesNotContain("iVBORw0KGgoQRSEGREDO");
		for (int i = 0; i < 3; i++) {
			avancar(2000);
			ciclo();
		}
		assertThat(connects()).as("nenhum connect depois").isEqualTo(1);
	}

	// port: test_ca35c_1_qr_vazio_na_resposta_nao_marca
	@Test
	void ca07_14_resposta_do_connect_com_qr_vazio_nao_marca() {
		long id = fechado();
		evo.corpoDoConnect("{\"base64\":\"\",\"count\":0}");
		ciclo();
		assertThat(motivoDe(id)).isEqualTo("reconectando");
	}

	// port: test_ca35c_2_connect_do_painel_com_qr_nao_marca_e_serve_o_qr
	@Test
	void ca07_14_connect_do_painel_com_qr_nao_marca_e_serve_o_qr() {
		evo.qrNoConnect(true);
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		var r = qr(id);
		assertThat(corpo(r).get("qr").get("base64").asString()).isEqualTo(qrPng(1));
		assertThat(motivoDe(id)).isNull();
	}

	// port: test_ca35c_3_seis_respondidas_sem_qr_marcam_e_a_setima_nao_sai, test_ca35c_3_limite_e_6
	@Test
	void ca07_14_a_6a_reconexao_respondida_sem_open_marca_a_sessao_perdida_e_a_7a_nao_sai(CapturedOutput saida) {
		long id = fechado();
		for (int k = 1; k <= 5; k++) {
			ciclo();
			avancar(1801);
			assertThat(motivoDe(id)).as("na " + k + "a ainda nao marca").isEqualTo("reconectando");
		}
		assertThat(saida.getAll()).doesNotContain(SEIS);
		ciclo(); // a 6a
		assertThat(connects()).isEqualTo(6);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(saida.getAll()).contains(SEIS);
		avancar(1801);
		ciclo();
		assertThat(connects()).as("a 7a nao sai").isEqualTo(6);
	}

	// port: test_ca35c_4_connect_que_falha_nao_conta_nem_zera, test_ca35_4_connect_que_falha_nao_derruba_o_ciclo_e_conta_a_tentativa
	@Test
	void ca07_14_connect_que_falha_nao_conta_nem_zera_o_contador(CapturedOutput saida) {
		long id = fechado();
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		evo.falhar("connect", "500");
		for (int k = 0; k < 3; k++) {
			ciclo(); // nao derruba o ciclo
			avancar(1801);
		}
		assertThat(motivoDe(id)).as("5 respondidas e 3 falhas: ainda nao marca").isEqualTo("reconectando");
		assertThat(saida.getAll()).contains("Reconexão automática da instância b falhou: ErroEvolution");
	}

	@Test
	void ca07_14_cinco_respondidas_tres_falhas_e_uma_respondida_marcam_na_ultima() {
		long id = fechado();
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		evo.falhar("connect", "500");
		for (int k = 0; k < 3; k++) {
			ciclo();
			avancar(1801);
		}
		evo.zerar();
		evo.instancia("b", "close", null);
		evo.instancia(principal(), "open", JID_PRINCIPAL);
		evo.qrNoConnect(false);
		ciclo();
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
	}

	// port: test_ca35c_5_open_zera_o_contador, test_ca35c_5_verificacao_com_open_zera_o_contador
	@Test
	void ca07_14_open_zera_o_contador() {
		long id = fechado();
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		evo.instancias().get("b").estado = "open";
		verificacao.verificarNumeros();
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		assertThat(motivoDe(id)).as("5 depois do open: o contador recomecou").isEqualTo("reconectando");
	}

	// port: test_ca35c_5_acao_do_painel_zera_o_contador
	@Test
	void ca07_14_acao_do_painel_zera_o_contador() {
		long id = fechado();
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		evo.instancias().get("b").estado = "close";
		reconectar(id);
		avancar(1801); // fora do pareamento e das janelas
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		assertThat(motivoDe(id)).isEqualTo("reconectando");
	}

	// port: test_ca35c_5_exclusao_zera_o_contador
	@Test
	void ca07_14_exclusao_zera_o_contador() {
		long id = fechado();
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		estado.esquecer(num(id));
		for (int k = 0; k < 5; k++) {
			ciclo();
			avancar(1801);
		}
		assertThat(motivoDe(id)).isEqualTo("reconectando");
	}

	// port: test_ca35c_6_aviso_da_d1_uma_vez_e_sem_qr_no_log, test_ca35c_6_aviso_da_d2_uma_vez_e_info_sem_qr
	@Test
	void ca07_14_cada_connect_automatico_grava_o_info_sem_qr(CapturedOutput saida) {
		fechado();
		ciclo();
		assertThat(saida.getAll()).contains("Instância b: connect automático respondeu sem QR");
	}

	@Test
	void ca07_14_falha_do_connect_grava_o_error_sem_derrubar_o_ciclo(CapturedOutput saida) {
		long id = fechado();
		evo.falhar("connect", "derrubar");
		var problemas = verificacao.verificarNumeros();
		assertThat(saida.getAll()).contains("Reconexão automática da instância b falhou: ErroEvolution");
		assertThat(problemas).isNotNull();
		assertThat(statusDe(id)).isEqualTo("desconectado");
	}

	// port: test_ca35c_7_api_numeros_mostra_sessao_encerrada
	@Test
	void ca07_14_sessao_perdida_aparece_como_sessao_encerrada_em_api_numeros() {
		evo.qrNoConnect(true);
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		verificacao.verificarNumeros();
		assertThat(numeroDaLista(id).get("motivo").asString()).isEqualTo("sessao_encerrada");
	}
}
