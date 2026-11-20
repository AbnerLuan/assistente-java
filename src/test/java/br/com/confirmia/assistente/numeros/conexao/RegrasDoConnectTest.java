package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;

/**
 * CA07.10: as regras do connect (D4, CA35.2 e CA35.3). O connect so sai por {@code iniciarConexao}, com lock justo por
 * instancia, a janela de 60 s entre connects e a de 30 s depois de atividade da Evolution.
 */
class RegrasDoConnectTest extends BaseDeConexao {

	private ResultadoDaConexao iniciar(long id, String estadoDaEvolution) {
		return maquina.iniciarConexao(num(id), "manual", estadoDaEvolution, null);
	}

	// port: test_ca35_3_duas_chamadas_simultaneas_um_connect
	@RepeatedTest(3)
	void ca07_10_duas_chamadas_simultaneas_dao_um_connect_so() throws Exception {
		long id = numero("b", "close");
		evo.atrasar("connect", 250);
		var r = emParalelo(List.<Supplier<MvcResult>>of(() -> qr(id), () -> reconectar(id)));
		assertThat(r).allSatisfy(x -> assertThat(status(x)).isEqualTo(200));
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_3_cinquenta_chamadas_simultaneas_um_connect
	@Test
	void ca07_10_cinquenta_chamadas_simultaneas_dao_um_connect_so() throws Exception {
		long id = numero("b", "close");
		evo.atrasar("connect", 300);
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 50; i++) {
			tarefas.add(() -> qr(id));
		}
		var r = emParalelo(tarefas);
		assertThat(r).allSatisfy(x -> assertThat(status(x)).isEqualTo(200));
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_3_qr_e_verificacao_periodica_em_corrida_um_connect, test_ca35c_7_duas_reconexoes_simultaneas_dao_um_connect
	@RepeatedTest(3)
	void ca07_10_qr_e_verificacao_periodica_em_corrida_dao_um_connect_so() throws Exception {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		evo.atrasar("connect", 250);
		emParalelo(List.<Supplier<Object>>of(() -> qr(id), () -> verificacao.verificarNumeros()));
		assertThat(connects()).isEqualTo(1);
	}

	@Test
	void ca07_10_duas_verificacoes_simultaneas_dao_um_connect_so() throws Exception {
		numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		evo.atrasar("connect", 250);
		emParalelo(List.<Supplier<Object>>of(() -> verificacao.verificarNumeros(), () -> verificacao.verificarNumeros()));
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_3_instancias_diferentes_tem_locks_independentes
	@Test
	void ca07_10_instancias_diferentes_nao_se_bloqueiam() throws Exception {
		long b = numero("b", "close");
		long c = numero("c", "close");
		var encontro = new CountDownLatch(2);
		var passou = new AtomicBoolean(true);
		evo.aoReceber("connect", p -> {
			encontro.countDown();
			try {
				if (!encontro.await(4, TimeUnit.SECONDS)) {
					passou.set(false); // o outro connect nunca chegou enquanto este segurava o lock
				}
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		var r = emParalelo(List.<Supplier<MvcResult>>of(() -> qr(b), () -> qr(c)));
		assertThat(r).allSatisfy(x -> assertThat(status(x)).isEqualTo(200));
		assertThat(passou).as("os dois connects ficaram em voo ao mesmo tempo").isTrue();
		assertThat(connects()).isEqualTo(2);
	}

	// port: test_ca35_3_dentro_de_60s_nada_sai_e_na_borda_sai
	@Test
	void ca07_10_connect_a_59_s_do_anterior_nao_sai_e_a_60_s_sai() {
		long id = numero("b", "close");
		assertThat(iniciar(id, "close").qr()).isEqualTo(qrPng(1));
		assertThat(connects()).isEqualTo(1);
		avancar(59);
		assertThat(iniciar(id, "close").estado()).isEqualTo("close");
		assertThat(connects()).isEqualTo(1);
		avancar(1);
		assertThat(iniciar(id, "close").estado()).isEqualTo("connecting");
		assertThat(connects()).isEqualTo(2);
	}

	// port: test_ca35_3_so_o_estado_close_chama_o_connect
	@ParameterizedTest
	@ValueSource(strings = { "connecting", "open", "refused", "", "CLOSE" })
	void ca07_10_so_o_estado_close_chama_o_connect(String estadoDaEvolution) {
		long id = numero("b", estadoDaEvolution);
		var r = iniciar(id, estadoDaEvolution);
		assertThat(connects()).isZero();
		assertThat(r.estado()).isEqualTo(estadoDaEvolution.equals("open") ? "open" : "connecting");
		assertThat(r.qr()).isNull();
	}

	@Test
	void ca07_10_sem_o_estado_do_chamador_consulta_a_evolution_primeiro() {
		long id = numero("b", "close");
		var r = iniciar(id, null);
		assertThat(ordem()).containsExactly("state", "connect");
		assertThat(r.estado()).isEqualTo("connecting");
	}

	@Test
	void ca07_10_estado_open_consultado_devolve_open_sem_connect() {
		long id = numero("b", "open");
		var r = iniciar(id, null);
		assertThat(r.estado()).isEqualTo("open");
		assertThat(r.qr()).isNull();
		assertThat(connects()).isZero();
	}

	@Test
	void ca07_10_connecting_devolve_o_qr_vigente() {
		long id = numero("b", "connecting");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(4));
		assertThat(iniciar(id, "connecting").qr()).isEqualTo(qrPng(4));
	}

	// port: test_ca35_3_connect_que_falhou_tambem_conta_para_a_janela
	@Test
	void ca07_10_connect_que_falhou_tambem_conta_para_a_janela() {
		long id = numero("b", "close");
		evo.falhar("connect", "500");
		assertThatThrownBy(() -> iniciar(id, "close")).isInstanceOf(ErroEvolution.class);
		assertThat(connects()).isEqualTo(1);
		assertThat(iniciar(id, "close").estado()).as("a falha tambem conta: nada de rajada").isEqualTo("close");
		assertThat(connects()).isEqualTo(1);
		assertThat(estado.ultimoConnect("b")).isPresent();
	}

	// port: test_ca35_3_lock_e_liberado_depois_de_erro
	@Test
	@org.junit.jupiter.api.Timeout(30)
	void ca07_10_o_lock_e_liberado_depois_de_erro() {
		long id = numero("b", "close");
		evo.falhar("connect", "derrubar");
		assertThatThrownBy(() -> iniciar(id, "close")).isInstanceOf(ErroEvolution.class);
		evo.falhar("connect", "inesperado");
		avancar(60);
		assertThatThrownBy(() -> iniciar(id, "close")).isInstanceOf(ErroEvolution.class);
		evo.zerar();
		evo.instancia("b", "close", null);
		avancar(60);
		assertThat(iniciar(id, "close").estado()).isEqualTo("connecting");
	}

	// port: test_ca35_2_close_logo_depois_do_connecting_do_webhook_nao_reconecta
	@Test
	void ca07_10_connecting_do_webhook_ha_menos_de_30_s_segura_o_connect() {
		long id = numero("b", "close");
		conexao(id, "connecting");
		avancar(29);
		assertThat(iniciar(id, "close").estado()).isEqualTo("close");
		assertThat(connects()).isZero();
		avancar(1); // 30 s exatos: a janela e < 30
		assertThat(iniciar(id, "close").estado()).isEqualTo("connecting");
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_4_queda_com_reconexao_automatica_da_evolution_nao_gera_connect
	@ParameterizedTest
	@ValueSource(strings = { "open", "connecting", "close" })
	void ca07_10_qualquer_connection_update_menos_logout_segura_o_connect_por_30_s(String state) {
		long id = numero("b", "close");
		conexao(id, state, state.equals("close") ? 515 : null);
		assertThat(iniciar(id, "close").estado()).isEqualTo("close");
		assertThat(connects()).isZero();
	}

	@Test
	void ca07_10_qrcode_updated_ha_menos_de_30_s_tambem_segura_o_connect() {
		long id = numero("b", "close");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		assertThat(iniciar(id, "close").estado()).isEqualTo("close");
		assertThat(connects()).isZero();
		avancar(30);
		assertThat(iniciar(id, "close").estado()).isEqualTo("connecting");
	}

	// port: test_ca35_4_close_estavel_por_mais_de_30s_chama_connect
	@Test
	void ca07_10_close_estavel_por_mais_de_30_s_chama_o_connect() {
		long id = numero("b", "close");
		conexao(id, "close", 408);
		avancar(31);
		assertThat(iniciar(id, "close").estado()).isEqualTo("connecting");
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_4_close_401_nao_renova_a_janela, test_ca35_4_close_loggedout_em_texto_nao_renova_a_janela
	@ParameterizedTest
	@ValueSource(strings = { "401", "loggedOut", "LOGGEDOUT", " 401 " })
	void ca07_10_close_com_401_ou_loggedout_nao_renova_a_janela_de_30_s(String motivo) {
		long id = numero("b", "close");
		Object valor = motivo.trim().matches("\\d+") && !motivo.startsWith(" ") ? (Object) Integer.parseInt(motivo) : motivo;
		conexao(id, "close", valor);
		assertThat(estado.ultimoAtivo("b")).isEmpty();
		assertThat(iniciar(id, "close").estado()).isEqualTo("connecting");
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_4_close_sem_motivo_renova_a_janela
	@Test
	void ca07_10_close_sem_motivo_renova_a_janela() {
		long id = numero("b", "close");
		conexao(id, "close");
		assertThat(estado.ultimoAtivo("b")).isPresent();
		assertThat(iniciar(id, "close").estado()).isEqualTo("close");
		assertThat(connects()).isZero();
	}

	// port: test_ca35_2_close_515_depois_de_muito_tempo_de_qr_aberto_segura_o_connect_por_30s
	@Test
	void ca07_10_close_515_muito_depois_do_qr_aberto_segura_o_connect_por_30_s() {
		long id = numero("b", "close");
		qr(id);
		avancar(200);
		conexao(id, "close", 515);
		avancar(29);
		evo.instancias().get("b").estado = "close";
		assertThat(status(qr(id))).isEqualTo(200);
		assertThat(connects()).isEqualTo(1);
		avancar(2);
		evo.instancias().get("b").estado = "close";
		qr(id);
		assertThat(connects()).isEqualTo(2);
	}

	// port: test_ca35_2_leitura_do_qr_depois_de_60s_do_connect_nao_gera_segundo_connect
	@Test
	void ca07_10_leitura_do_qr_depois_de_60_s_do_connect_nao_gera_segundo_connect() {
		long id = numero("b", "close");
		qr(id);
		avancar(70);
		conexao(id, "connecting");
		avancar(1);
		evo.instancias().get("b").estado = "close";
		qr(id);
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_2_cenario_do_diagnostico_um_connect_so
	@Test
	void ca07_10_cenario_do_diagnostico_qr_lido_close_connecting_open_em_4_s_da_um_connect_so() {
		long id = numero("b", "close");
		qr(id); // t=0
		avancar(1);
		conexao(id, "close", 515);
		evo.instancias().get("b").estado = "close";
		avancar(2);
		assertThat(status(qr(id))).isEqualTo(200); // t=3
		conexao(id, "connecting");
		evo.instancias().get("b").estado = "connecting";
		avancar(1);
		conexao(id, "open");
		evo.instancias().get("b").estado = "open";
		avancar(2);
		var r = qr(id); // t=6
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectado");
		assertThat(connects()).isEqualTo(1);
	}

	// port: test_ca35_2_painel_a_cada_3s_com_instancia_fechada_um_connect_por_minuto
	@Test
	void ca07_10_painel_a_cada_3_s_com_instancia_fechada_da_um_connect_por_minuto() {
		long id = numero("b", "close");
		for (int i = 0; i < 42; i++) { // t = 0, 3, ..., 123
			evo.instancias().get("b").estado = "close";
			assertThat(status(qr(id))).isEqualTo(200);
			avancar(3);
		}
		assertThat(connects()).isEqualTo(3); // t = 0, 60, 120
	}

	@Test
	void ca07_10_o_connect_so_sai_por_um_lugar_nenhuma_rota_alem_do_qr_e_reconectar_chama_connect() {
		long id = numero("b", "close");
		get("/api/numeros");
		consultarStatus(id);
		sincronizar(id);
		assertThat(connects()).isZero();
		assertThat(status(qr(id))).isEqualTo(200); // e o /qr, sim
		assertThat(connects()).isEqualTo(1);
	}
}
