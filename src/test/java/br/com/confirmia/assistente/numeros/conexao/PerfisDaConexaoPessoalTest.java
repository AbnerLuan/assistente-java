package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** CA07.20 no PESSOAL: nada opera instancia atend-*; 409 do outro perfil e 404 sem Evolution (CA35.10, garantia 8). */
@ExtendWith(OutputCaptureExtension.class)
class PerfisDaConexaoPessoalTest extends BaseDeConexao {

	static final String OUTRO_PERFIL = "A conexão deste número é do outro perfil: esta instalação não a opera";

	// port: test_ca35_10_iniciar_conexao_recusa_instancia_de_outro_perfil
	@Test
	void ca07_20_iniciar_conexao_de_instancia_do_outro_perfil_lanca_sem_pedido_nenhum() {
		long id = semearNumero("atend-b");
		evo.instancia("atend-b", "close", null);
		assertThatThrownBy(() -> maquina.iniciarConexao(num(id), "manual", "close", "iniciar"))
			.isInstanceOf(InstanciaDeOutroPerfil.class);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(estado.pareamentoDe(id)).as("lanca antes de mexer no estado").isEmpty();
		assertThat(estado.ultimoConnect("atend-b")).isEmpty();
	}

	// port: test_ca35_10_guardar_qr_e_atualizar_status_ignoram_outro_perfil, test_ca35_10_pessoal_ignora_qrcode_de_instancia_atend, test_ca35b_7_qr_de_instancia_de_outro_perfil_continua_ignorado
	@Test
	void ca07_20_guardar_qr_e_atualizar_status_ignoram_o_outro_perfil() {
		long id = semearNumero("atend-b");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		conexao(id, "close", 401);
		for (int i = 0; i < 10; i++) {
			conexao(id, "close", 440);
		}
		assertThat(estado.qrAtual("atend-b")).isEmpty();
		assertThat(estado.motivoDaQueda("atend-b")).isNull();
		assertThat(estado.conflitoAtivo("atend-b")).isFalse();
		assertThat(estado.ultimoAtivo("atend-b")).isEmpty();
		assertThat(statusDe(id)).isEqualTo("desconhecido");
	}

	@Test
	void ca07_20_qr_e_reconectar_de_numero_do_outro_perfil_dao_409_sem_pedido_e_com_o_error(CapturedOutput saida) {
		long id = semearNumero("atend-b");
		evo.instancia("atend-b", "close", null);
		espera(qr(id), 409, OUTRO_PERFIL);
		espera(reconectar(id), 409, OUTRO_PERFIL);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(saida.getAll()).contains("Instância atend-b é do outro perfil");
		assertThat(statusDe(id)).isEqualTo("desconhecido");
	}

	// port: test_ca35_10_pessoal_nao_reconecta_instancia_atend
	@Test
	void ca07_20_verificacao_nao_consulta_nem_reconecta_nem_avisa_numero_do_outro_perfil() {
		semearNumero("atend-b", "desconectado", "2026-10-12T09:00:00");
		evo.instancia("atend-b", "open", JID_A);
		evo.instancia("c", "open", JID_A);
		semearNumero("c", "conectado", "2026-10-12T10:00:00");
		verificacao.verificarNumeros();
		assertThat(evo.chamadas("state").stream().filter(p -> p.caminho().endsWith("/atend-b"))).isEmpty();
		assertThat(connects()).isZero();
		assertThat(avisoDe(jdbc.sql("SELECT id FROM numero WHERE instancia = 'atend-b'").query(Long.class).single())).isNull();
	}

	// port: test_ca35b_5_status_no_pessoal_devolve_o_estado (parte da conferencia de perfil)
	@ParameterizedTest
	@CsvSource({ "GET,/api/numeros/999999/qr", "POST,/api/numeros/999999/reconectar", "POST,/api/numeros/999999/desconectar",
			"GET,/api/numeros/999999/status", "POST,/api/numeros/999999/sincronizar-webhook" })
	void ca07_20_numero_inexistente_da_404_sem_evolution_em_todas_as_rotas(String metodo, String url) {
		var r = enviar(metodo, url, tokenDoDono(), null);
		espera(r, 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca07_20_patch_e_delete_de_numero_inexistente_tambem_dao_404_sem_evolution() {
		espera(patch(999999, corpoJson("apelido", "X")), 404, "Número não encontrado");
		espera(delete(999999), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}
}
