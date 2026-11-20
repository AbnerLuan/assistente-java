package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** CA07.13: conflito de sessao (440, CA35.5): contagem na janela movel, log a cada 30 min, motivo, healthchecks. */
@ExtendWith(OutputCaptureExtension.class)
class Conflito440Test extends BaseDeConexao {

	private static final String ERRO = "Conflito de sessão na instância b: 10 conexões substituídas em 5 min";

	private void conflitos(long id, int n) {
		for (int i = 0; i < n; i++) {
			conexao(id, "close", 440);
		}
	}

	private static int ocorrencias(String texto, String trecho) {
		return texto.split(java.util.regex.Pattern.quote(trecho), -1).length - 1;
	}

	// port: test_ca35_5_nove_440_nao_alertam
	@Test
	void ca07_13_nove_440_em_5_min_nao_alertam(CapturedOutput saida) {
		long id = numero("b", "open");
		conflitos(id, 9);
		assertThat(estado.conflitoAtivo("b")).isFalse();
		assertThat(saida.getAll()).doesNotContain("Conflito de sessão");
		assertThat(motivoDe(id)).isNull();
	}

	// port: test_ca35_5_dez_440_logam_error_e_vao_para_o_healthchecks, test_ca35_5_healthchecks_recebe_fail_com_conflito_de_sessao
	@Test
	void ca07_13_dez_440_alertam_com_o_error_e_a_verificacao_manda_fail_com_conflito(CapturedOutput saida) {
		long id = numero("b", "open", "conectado", "2026-10-12T10:00:00");
		conflitos(id, 10);
		assertThat(estado.conflitoAtivo("b")).isTrue();
		assertThat(saida.getAll()).contains(ERRO);
		verificacao.verificarNumeros();
		var fail = hc.pings().stream().filter(p -> p.metodo().equals("POST")).findFirst().orElseThrow();
		assertThat(fail.caminho()).isEqualTo("/" + br.com.confirmia.assistente.numeros.HealthchecksFalso.SEGREDO + "/fail");
		assertThat(fail.corpo()).isEqualTo("Desconectados: B (conflito de sessão)");
		assertThat(fail.contentType()).isEqualTo("text/plain; charset=utf-8");
	}

	// port: test_ca35_5_menos_de_dez_440_pinga_sucesso
	@Test
	void ca07_13_menos_de_dez_440_pinga_sucesso() {
		long id = numero("b", "open", "conectado", "2026-10-12T10:00:00");
		conflitos(id, 9);
		verificacao.verificarNumeros();
		assertThat(hc.pings()).hasSize(1);
		assertThat(hc.pings().getFirst().metodo()).isEqualTo("GET");
	}

	// port: test_ca35_5_janela_movel_de_5_min
	@Test
	void ca07_13_a_janela_e_movel_os_mais_antigos_saem() {
		long id = numero("b", "open");
		conflitos(id, 9);
		avancar(200);
		conflitos(id, 1);
		assertThat(estado.conflitoAtivo("b")).isTrue(); // 10 em 200 s
		avancar(101); // os 9 primeiros com 301 s: fora; sobra 1
		assertThat(estado.conflitoAtivo("b")).isFalse();
	}

	// port: test_ca35_5_borda_exata_da_janela_conta
	@Test
	void ca07_13_um_440_na_borda_exata_de_300_s_ainda_conta_e_a_301_s_nao() {
		long id = numero("b", "open");
		conflitos(id, 9);
		avancar(300);
		conflitos(id, 1);
		assertThat(estado.conflitoAtivo("b")).as("9 com exatos 300 s + 1 novo = 10").isTrue();
		long c = numero("c", "open");
		conflitos(c, 9);
		avancar(301);
		conflitos(c, 1);
		assertThat(estado.conflitoAtivo("c")).isFalse();
	}

	// port: test_ca35_5_log_no_maximo_uma_vez_a_cada_30_min
	@Test
	void ca07_13_o_error_sai_no_maximo_uma_vez_a_cada_30_min(CapturedOutput saida) {
		long id = numero("b", "open");
		conflitos(id, 10);
		conflitos(id, 5);
		assertThat(ocorrencias(saida.getAll(), "Conflito de sessão na instância b")).isEqualTo(1);
		avancar(1799);
		conflitos(id, 10);
		assertThat(ocorrencias(saida.getAll(), "Conflito de sessão na instância b")).as("a 1799 s do primeiro log").isEqualTo(1);
		avancar(1); // 1800 s: >= 1800 volta a logar
		conflitos(id, 10);
		assertThat(ocorrencias(saida.getAll(), "Conflito de sessão na instância b")).isEqualTo(2);
	}

	// port: test_ca35_5_conflito_de_uma_instancia_nao_conta_para_outra
	@Test
	void ca07_13_o_conflito_de_uma_instancia_nao_conta_para_outra() {
		long b = numero("b", "open");
		long c = numero("c", "open");
		conflitos(b, 10);
		conflitos(c, 5);
		assertThat(estado.conflitoAtivo("b")).isTrue();
		assertThat(estado.conflitoAtivo("c")).isFalse();
	}

	// port: test_ca35_5_so_440_conta
	@Test
	void ca07_13_so_o_440_conta() {
		long id = numero("b", "open");
		for (int motivo : new int[] { 401, 408, 428, 500, 515 }) {
			for (int i = 0; i < 5; i++) {
				conexao(id, "close", motivo);
			}
		}
		assertThat(estado.conflitoAtivo("b")).isFalse();
		conexao(id, "close", 44);
		conexao(id, "close", 4400);
		conexao(id, "close", "44");
		assertThat(estado.conflitoAtivo("b")).isFalse();
	}

	// port: test_ca35_5_440_como_texto_conta
	@Test
	void ca07_13_440_como_texto_tambem_conta() {
		long id = numero("b", "open");
		for (int i = 0; i < 10; i++) {
			conexao(id, "close", i % 2 == 0 ? "440" : " 440 ");
		}
		assertThat(estado.conflitoAtivo("b")).isTrue();
	}

	// port: test_ca35_5_estado_que_nao_e_close_com_440_tambem_conta
	@ParameterizedTest
	@ValueSource(strings = { "open", "connecting", "lixo" })
	void ca07_13_o_440_conta_em_qualquer_estado(String state) {
		long id = numero("b", "open");
		for (int i = 0; i < 10; i++) {
			conexao(id, state, 440);
		}
		assertThat(estado.conflitoAtivo("b")).isTrue();
	}

	// port: test_ca35_9_motivo_conflito, test_ca35_9_conflito_tem_precedencia_sobre_logout
	@Test
	void ca07_13_com_o_conflito_ativo_o_motivo_e_conflito_antes_de_sessao_encerrada() {
		long id = numero("b", "close");
		conexao(id, "close", 401);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		conflitos(id, 10);
		assertThat(motivoDe(id)).isEqualTo("conflito");
		assertThat(estado.sessaoEncerrada("b")).as("o close de queda (440) nao apaga a marca do logout").isTrue();
	}

	// port: test_ca35_5_conflito_ativo_suspende_a_reconexao_automatica
	@Test
	void ca07_13_conflito_ativo_suspende_a_reconexao_automatica() {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		conflitos(id, 10);
		evo.instancias().get("b").estado = "close";
		avancar(61);
		conflitos(id, 10);
		verificacao.verificarNumeros();
		assertThat(connects()).isZero();
	}

	// port: test_ca35_5_conflito_acaba_quando_a_janela_esvazia
	@Test
	void ca07_13_o_conflito_acaba_quando_a_janela_esvazia() {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		conflitos(id, 10);
		assertThat(motivoDe(id)).isEqualTo("conflito");
		avancar(301);
		assertThat(estado.conflitoAtivo("b")).isFalse();
		assertThat(motivoDe(id)).isNotEqualTo("conflito");
	}
}
