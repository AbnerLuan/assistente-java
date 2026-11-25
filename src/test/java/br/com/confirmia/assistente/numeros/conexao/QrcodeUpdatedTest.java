package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import br.com.confirmia.assistente.base.teste.Propaga;

/** CA07.11: qrcode.updated (D13, 35b D1): guardar o QR em memoria, QR sem pareamento = sessao perdida. */
@ExtendWith(OutputCaptureExtension.class)
class QrcodeUpdatedTest extends BaseDeConexao {

	private static final String B64 = EvolutionFalsa.qr(1);
	private static final String AVISO_SEM_QR = "qrcode.updated da instância b sem QR utilizável: ignorado";
	private static final String AVISO_PERDIDA = "Instância b: a sessão não existe mais na Evolution (pediu QR sem pareamento): leia o QR de novo";

	private long conectando() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		return id;
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"qrcode\":{\"base64\":\"data:image/png;base64,QUJD\"}}",
			"{\"base64\":\"data:image/png;base64,QUJD\"}", "{\"qrcode\":\"QUJD\"}"})
	void ca07_11_os_tres_formatos_do_payload_guardam_o_qr(String payload) {
		long id = conectando();
		maquina.guardarQr(num(id), JSON.readTree(payload));
		assertThat(estado.qrAtual("b")).hasValue("data:image/png;base64,QUJD");
		assertThat(estado.ultimoAtivo("b")).as("o QR chegando tambem e atividade").isPresent();
	}

	// port: test_ca35_8_payload_invalido_do_qrcode_updated_e_ignorado
	@ParameterizedTest
	@ValueSource(strings = {"{}", "null", "[]", "\"AAAA\"", "7", "{\"qrcode\":{\"base64\":123}}",
			"{\"base64\":\"data:text/html;base64,AAAA\"}", "{\"qrcode\":7}", "{\"qrcode\":{}}", "{\"base64\":\"\"}"})
	void ca07_11_qualquer_outro_payload_da_o_warning_sem_o_conteudo_e_nao_guarda(String payload, CapturedOutput saida) {
		long id = conectando();
		maquina.guardarQr(num(id), JSON.readTree(payload));
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(saida.getAll()).contains(AVISO_SEM_QR);
		assertThat(saida.getAll()).doesNotContain("text/html");
		assertThat(motivoDe(id)).as("payload invalido nao marca sessao perdida").isNull();
	}

	// port: test_ca35_8_qr_invalido_nao_apaga_o_valido
	@Test
	void ca07_11_payload_invalido_nao_apaga_o_qr_valido() {
		long id = conectando();
		qrcode(id, qrPng(1));
		maquina.guardarQr(num(id), JSON.readTree("{\"base64\":\"javascript:alert(1)\"}"));
		assertThat(estado.qrAtual("b")).hasValue(qrPng(1));
	}

	// port: test_ca35_8_open_apaga_o_qr
	@Test
	void ca07_11_o_open_apaga_o_qr() {
		long id = conectando();
		qrcode(id, qrPng(1));
		conexao(id, "open");
		assertThat(estado.qrAtual("b")).isEmpty();
	}

	// ---------------------------------------------------------------- QR sem pareamento (35b D1)

	// port: test_ca35b_1_qr_sem_pareamento_e_sem_connect_automatico_tambem_marca, test_ca35b_1_qr_sem_pareamento_nao_e_servido
	@Test
	void ca07_11_qr_sem_nenhum_pareamento_marca_a_sessao_perdida_e_nao_e_servido(CapturedOutput saida) {
		long id = numero("b", "connecting");
		qrcode(id, qrPng(1));
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.motivoDaQueda("b")).isEqualTo("401");
		assertThat(saida.getAll()).contains(AVISO_PERDIDA);
		assertThat(saida.getAll()).doesNotContain(EvolutionFalsa.qr(1));
		assertThat(estado.pareamentoDe(id)).isEmpty();
	}

	// port: test_ca35b_1_pareamento_vencido_conta_como_sem_pareamento
	@Test
	void ca07_11_pareamento_vencido_ha_mais_de_5_min_conta_como_sem_pareamento() {
		long id = conectando();
		avancar(301);
		qrcode(id, qrPng(1));
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(estado.qrAtual("b")).isEmpty();
	}

	// port: test_ca35b_1_qr_no_limite_exato_do_prazo_ainda_e_pareamento
	@Test
	void ca07_11_qr_no_limite_exato_de_300_s_ainda_e_pareamento() {
		long id = conectando();
		avancar(300);
		qrcode(id, qrPng(1));
		assertThat(motivoDe(id)).isNull();
		assertThat(estado.qrAtual("b")).hasValue(qrPng(1));
	}

	// port: test_ca35b_1_qr_da_reconexao_automatica_marca_sessao_encerrada_e_para_os_connects
	@Test
	void ca07_11_qr_de_connect_automatico_marca_a_sessao_encerrada_e_para_os_connects() {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		evo.qrNoConnect(false);
		verificacao.verificarNumeros(); // connect automatico, respondido sem QR
		assertThat(connects()).isEqualTo(1);
		assertThat(estado.origemDoConnect("b")).hasValue("automática");
		qrcode(id, qrPng(1));
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(estado.qrAtual("b")).isEmpty();
		for (int i = 0; i < 4; i++) {
			avancar(1900);
			evo.instancias().get("b").estado = "close";
			verificacao.verificarNumeros();
		}
		assertThat(connects()).as("nenhum connect depois da marca").isEqualTo(1);
	}

	// port: test_ca35b_1_dois_qr_seguidos_sem_pareamento_logam_uma_vez_e_nao_chamam_connect, test_ca35b_4_log_uma_vez_por_instancia_sem_o_qr
	@Test
	void ca07_11_dois_qr_seguidos_sem_pareamento_logam_o_aviso_uma_vez_so(CapturedOutput saida) {
		long id = numero("b", "close");
		qrcode(id, qrPng(1));
		qrcode(id, qrPng(2));
		assertThat(saida.getAll().split(java.util.regex.Pattern.quote(AVISO_PERDIDA), -1)).hasSize(2);
		assertThat(connects()).isZero();
	}

	// port: test_ca35b_4_aviso_volta_a_sair_depois_de_nova_perda_apos_reiniciar
	@Test
	void ca07_11_o_aviso_volta_a_sair_depois_de_reiniciar_o_estado(CapturedOutput saida) {
		long id = numero("b", "close");
		qrcode(id, qrPng(1));
		estado.reiniciar();
		qrcode(id, qrPng(2));
		assertThat(saida.getAll().split(java.util.regex.Pattern.quote(AVISO_PERDIDA), -1)).hasSize(3);
	}

	// port: test_ca35b_2_qr_no_pareamento_pelo_qr_nao_marca_e_e_servido
	@Test
	void ca07_11_qr_no_pareamento_pelo_qr_nao_marca_e_e_servido() {
		long id = numero("b", "close");
		qr(id);
		qrcode(id, qrPng(9));
		assertThat(motivoDe(id)).isNull();
		assertThat(estado.qrAtual("b")).hasValue(qrPng(9));
	}

	// port: test_ca35b_2_qr_que_chega_durante_o_connect_do_reconectar_nao_marca
	@Test
	void ca07_11_qr_que_chega_durante_o_connect_do_reconectar_nao_marca() throws Exception {
		long id = numero("b", "close");
		var noConnect = new CountDownLatch(1);
		evo.aoReceber("connect", p -> {
			qrcode(id, qrPng(9)); // o qrcode.updated chega antes de o connect responder
			noConnect.countDown();
		});
		assertThat(status(reconectar(id))).isEqualTo(200);
		assertThat(noConnect.await(5, TimeUnit.SECONDS)).isTrue();
		assertThat(motivoDe(id)).isNull();
	}

	// port: test_ca35b_2_reconectar_depois_de_automatica_nao_marca
	@Test
	void ca07_11_reconectar_depois_de_connect_automatico_nao_marca() {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		evo.qrNoConnect(false);
		verificacao.verificarNumeros();
		avancar(61);
		evo.instancias().get("b").estado = "close";
		evo.qrNoConnect(true);
		reconectar(id);
		qrcode(id, qrPng(9));
		assertThat(motivoDe(id)).isNull();
		assertThat(estado.qrAtual("b")).hasValue(qrPng(9));
	}

	// port: test_ca35b_2_conectar_novo_nao_marca, test_ca35b_2_qr_durante_o_sincronizar_webhook_da_criacao_nao_marca
	@Test
	void ca07_11_qr_durante_o_webhook_set_da_criacao_nao_marca() {
		evo.aoReceber("webhook", p -> {
			long id = jdbc.sql("SELECT id FROM numero WHERE instancia = 'joao-vendas'").query(Long.class).single();
			maquina.guardarQr(num(id), JSON.valueToTree(mapa("qrcode", mapa("base64", qrPng(9)))));
		});
		var r = conectarNovo("joao-vendas", "J");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		long id = corpo(r).get("numero").get("id").asLong();
		assertThat(motivoDe(id)).isNull();
		assertThat(estado.sessaoPerdidaLogada("joao-vendas")).isFalse();
		assertThat(corpo(r).get("numero").get("status").asString()).isEqualTo("conectando");
	}

	// port: test_ca35b_2_connect_automatico_e_depois_qr_do_painel_antes_do_qr_chegar
	@Test
	void ca07_11_connect_automatico_e_depois_qr_do_painel_antes_do_qr_chegar_nao_marca() {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		evo.qrNoConnect(false);
		verificacao.verificarNumeros();
		assertThat(estado.origemDoConnect("b")).hasValue("automática");
		assertThat(status(qr(id))).isEqualTo(200); // o painel assume: a origem passa a "painel"
		assertThat(estado.origemDoConnect("b")).hasValue("painel");
		qrcode(id, qrPng(9));
		assertThat(motivoDe(id)).isNull();
	}

	// port: test_ca35b_3_connect_automatico_em_voo_nao_remarca_depois_do_qr_do_painel
	@Test
	void ca07_11_connect_automatico_em_voo_nao_remarca_depois_do_reconectar_do_painel() throws Exception {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		var emVoo = new CountDownLatch(1);
		evo.aoReceber("connect", p -> emVoo.countDown());
		evo.atrasar("connect", 500);
		var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			var automatico = pool.submit(Propaga.call(() -> verificacao.verificarNumeros()));
			assertThat(emVoo.await(10, TimeUnit.SECONDS)).isTrue();
			reconectar(id); // espera o lock do connect automatico (com QR: sessao perdida) e limpa a marca depois
			automatico.get(30, TimeUnit.SECONDS);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(motivoDe(id)).isNull();
		assertThat(connects()).isEqualTo(1);
	}

	// ---------------------------------------------------------------- pelo receptor (spec 03)

	// port: test_ca35_8_webhook_qrcode_updated_responde_200_e_o_qr_nunca_vai_para_banco_nem_log
	@Test
	void ca07_11_pelo_receptor_responde_200_guarda_o_qr_e_ele_nunca_vai_para_banco_nem_log(CapturedOutput saida) {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		esperar200(postarEvento("b", "qrcode.updated", mapa("qrcode", mapa("base64", qrPng(77)))));
		esperar(() -> estado.qrAtual("b").isPresent());
		assertThat(estado.qrAtual("b")).hasValue(qrPng(77));
		assertThat(despejoDoBanco()).doesNotContain(EvolutionFalsa.qr(77));
		assertThat(saida.getAll()).doesNotContain(EvolutionFalsa.qr(77));
		assertThat(texto(get("/api/numeros"))).doesNotContain(EvolutionFalsa.qr(77));
		assertThat(id).isPositive();
	}

	// port: test_ca35_8_webhook_qrcode_updated_invalido_sempre_200
	@ParameterizedTest
	@ValueSource(strings = {"{}", "null", "[]", "\"x\"", "123", "{\"qrcode\":{\"base64\":[1]}}"})
	void ca07_11_pelo_receptor_payload_invalido_responde_200_e_nao_guarda(String data) {
		numero("b", "connecting");
		esperar200(postarEventoCru("b", tokenDoWebhook("b"), "{\"event\":\"qrcode.updated\",\"instance\":\"b\",\"data\":" + data + "}"));
		assentar();
		assertThat(estado.qrAtual("b")).isEmpty();
	}

	@Test
	void ca07_11_pelo_receptor_instancia_de_outro_perfil_responde_200_e_nao_guarda() {
		semearNumero("atend-b");
		esperar200(postarEvento("atend-b", "qrcode.updated", mapa("qrcode", mapa("base64", qrPng(5)))));
		assentar();
		assertThat(estado.qrAtual("atend-b")).isEmpty();
		assertThat(estado.sessaoPerdidaLogada("atend-b")).isFalse();
	}

	// port: test_ca35_8_webhook_qrcode_updated_com_token_errado_nao_guarda
	@Test
	void ca07_11_pelo_receptor_token_errado_da_401_e_nada_e_guardado() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		var r = postarEventoCru("b", "token-errado-sintetico",
				mapa("event", "qrcode.updated", "instance", "b", "data", mapa("qrcode", mapa("base64", qrPng(5)))));
		assertThat(status(r)).isEqualTo(401);
		assentar();
		assertThat(estado.qrAtual("b")).isEmpty();
	}

	@Test
	void ca07_11_pelo_receptor_qr_sem_pareamento_marca_a_sessao_perdida() {
		long id = numero("b", "connecting");
		esperar200(postarEvento("b", "qrcode.updated", mapa("qrcode", mapa("base64", qrPng(5)))));
		esperar(() -> "sessao_encerrada".equals(motivoDe(id)));
		assertThat(estado.qrAtual("b")).isEmpty();
	}
}
